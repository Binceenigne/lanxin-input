#!/usr/bin/env python3
"""Explicit local-emulator clipboard replay: cross-app copies, alternate IME and cold restart.

Requires the project's main and test APKs already installed on emulator-5554. It rejects real
phones, uses only generated fixtures, keeps the old system clip in the separate test process's
memory, and restores original private preferences/history. No clipboard payload is logged.
"""
from pathlib import Path
import subprocess,shlex,time,json,hashlib,uuid,xml.etree.ElementTree as ET

def main():
    root=Path(__file__).resolve().parents[1];exe=root/'.dev/android-sdk/platform-tools/adb.exe';pkg='me.djyx.modularime';adb=[str(exe),'-s','emulator-5554'];component=pkg+'/.ime.ModularImeService';host=pkg+'.test/me.djyx.modularime.ImeHostActivity'
    def run(args,data=None,check=True):
        p=subprocess.run(adb+args,input=data,stdout=subprocess.PIPE,stderr=subprocess.PIPE,timeout=25)
        if check and p.returncode:raise RuntimeError('Emulator command failed without persisting clipboard output')
        return p.stdout

    def shell(*args,check=True):return run(['shell',shlex.join(list(args))],check=check).decode('utf-8','replace').strip()
    def read(rel):
        p=subprocess.run(adb+['exec-out','run-as',pkg,'cat',rel],stdout=subprocess.PIPE,stderr=subprocess.PIPE,timeout=15)
        return p.stdout if p.returncode==0 else None

    def write(rel,data):
        assert rel in ('shared_prefs/preferences.xml','files/clipboard-history/index.json')
        run(['shell','-T','run-as '+pkg+' sh -c '+shlex.quote('cat > '+rel)],data)
    def launch(extra=None):
        args=['am','start','-W','-f','0x10008000','-n',host]
        for key,kind,value in (extra or []):args.extend([kind,key,str(value).lower() if isinstance(value,bool)else str(value)])
        shell(*args)
    def manifest():
        raw=read('files/clipboard-history/index.json');return json.loads(raw) if raw else {'entries':[]}
    def verify(expected):
        until=time.monotonic()+8
        while time.monotonic()<until:
            entries={x['id'] for x in manifest()['entries']}
            if all(hashlib.sha256(text.encode()).hexdigest() in entries for text in expected):
                for text in expected:
                    id=hashlib.sha256(text.encode()).hexdigest();assert read('files/clipboard-history/'+id+'.txt')==text.encode()
                return
            time.sleep(.08)
        raise AssertionError('Not every controlled copy reached persistent storage')

    if shell('getprop','ro.kernel.qemu')!='1':raise RuntimeError('This replay only accepts a local emulator')
    original_ime=shell('settings','get','secure','default_input_method')
    original_prefs=read('shared_prefs/preferences.xml');assert original_prefs
    original_index=read('files/clipboard-history/index.json')
    if len(json.loads(original_index)['entries'] if original_index else [])>=294:raise RuntimeError('Refusing to evict existing history in this replay')
    values=ET.fromstring(original_prefs);assert values.tag=='map'
    fixture={'clipboardHistory':True,'private':False,'learning':False,'aiConsent':False,'aiInputMode':False,'aiInline':False,'aiProofread':False,'aiWake':False,'settingsAppearancePreview':False,'settingsAppearancePinned':False,'settingsHardwarePreview':False,'onboardingVersion':2,'excludedApps':''}
    for key,value in fixture.items():
        old=values.find("*[@name='"+key+"']")
        if old is not None:values.remove(old)
        if isinstance(value,bool):ET.SubElement(values,'boolean',{'name':key,'value':str(value).lower()})
        elif isinstance(value,int):ET.SubElement(values,'int',{'name':key,'value':str(value)})
        else:ET.SubElement(values,'string',{'name':key}).text=value
    modified=ET.tostring(values,encoding='utf-8',xml_declaration=True)
    nonce=uuid.uuid4().hex[:10];samples=[('plain','Clipboard fixture alpha '+nonce),('plain','Clipboard fixture beta '+nonce),('uri','https://example.test/clipboard-'+nonce),('html','<b>Rich clipboard '+nonce+'</b>'),('plain','Verification code delivery guide '+nonce)]
    expected=[value.replace('<b>','').replace('</b>','') for _,value in samples];ids=[hashlib.sha256(value.encode()).hexdigest() for value in expected]
    saved=False;complete=False;result={}
    try:
        shell('am','force-stop',pkg);write('shared_prefs/preferences.xml',modified)
        shell('am','start','-W','-n',pkg+'/.settings.MainActivity');shell('ime','set',component);launch();time.sleep(1.2)
        for index,(kind,text) in enumerate(samples):
            launch([('clipboardFixture','--es',text),('clipboardKind','--es',kind),('preserveClipboardFixture','--ez',True),('clipboardWithoutEditor','--ez',True)])
            saved=True
            try:verify(expected[:index+1])
            except Exception:
                current=ET.fromstring(read('shared_prefs/preferences.xml'))
                flags={k:current.find("*[@name='"+k+"']").attrib.get('value') for k in ['clipboardHistory','private']}
                dump=shell('dumpsys','activity','service',component)
                lines=[line.strip() for line in dump.splitlines() if any(k in line for k in ['mInputStarted=','mWindowAdded=','mInputViewStarted=','mInputViewShown='])]
                print(json.dumps({'failedCopy':index,'kind':kind,'flags':flags,'ime':shell('settings','get','secure','default_input_method'),'alive':bool(shell('pidof',pkg,check=False)),'count':len(manifest()['entries']),'imeFlags':lines}),flush=True)
                raise
        other='com.google.android.inputmethod.latin/com.android.inputmethod.latin.LatinIME'
        shell('ime','set',other);time.sleep(.3);assert shell('settings','get','secure','default_input_method')==other;verify(expected)
        shell('am','force-stop',pkg);assert not shell('pidof',pkg,check=False);verify(expected)
        shell('am','start','-W','-n',pkg+'/.settings.MainActivity');shell('ime','set',component);launch();verify(expected)
        apk=root/'app/build/outputs/apk/debug/app-debug.apk';digest=hashlib.sha256(apk.read_bytes()).hexdigest()
        installed=shell('pm','path',pkg).removeprefix('package:');assert shell('sha256sum',installed).split()[0]==digest
        result={'complete':True,'apkSha256':digest,'separateAppCopies':len(samples),'formats':['plain','uri','html-empty-fallback','documentation'],'copiedWithoutAnEditor':True,'persistedAfterSwitchToOtherIme':True,'persistedAfterForceStop':True,'persistedAfterColdStartAndSwitchBack':True,'untruncatedPayloadsVerified':True,'payloadsLogged':False}
        complete=True
    finally:
        # Stop the target before restoring its original private files. The separate test APK keeps
        # the user's previous system clip in memory, not in a log or a fixture file.
        shell('ime','set','com.google.android.inputmethod.latin/com.android.inputmethod.latin.LatinIME',check=False)
        shell('am','force-stop',pkg,check=False)
        if saved:
            try:launch([('restoreClipboardFixture','--ez',True),('clipboardWithoutEditor','--ez',True)])
            except Exception:result['systemClipRestoreUnavailable']=True
        if original_index is not None:write('files/clipboard-history/index.json',original_index)
        else:shell('run-as',pkg,'rm','-f','files/clipboard-history/index.json','files/clipboard-history/index.json.bak','files/clipboard-history/index.json.new')
        for id in ids:
            assert len(id)==64 and all(c in '0123456789abcdef' for c in id)
            shell('run-as',pkg,'rm','-f','files/clipboard-history/'+id+'.txt')
        write('shared_prefs/preferences.xml',original_prefs);shell('ime','set',original_ime)
        assert read('shared_prefs/preferences.xml')==original_prefs
        result['originalPreferencesRestored']=True;result['originalHistoryRestored']=read('files/clipboard-history/index.json')==original_index
        assert result['originalHistoryRestored']
    if complete:
        (root/'.dev/clipboard-device-evidence.json').write_text(json.dumps(result,indent=2)+'\n',encoding='utf-8')
        print(json.dumps(result))

if __name__ == "__main__":
    main()
