#!/usr/bin/env python3
"""Static consistency checks. Does NOT compile Android code or certify runtime security."""
import ast,json,re,xml.etree.ElementTree as ET
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]
NS='{http://schemas.android.com/apk/res/android}'
def main():
    checks=0
    def check(ok,msg):
        nonlocal checks
        if not ok: raise AssertionError(msg)
        checks+=1;print('PASS',msg)
    for f in sorted((ROOT/'tools').glob('*.py')):
        ast.parse(f.read_text(encoding='utf-8'),filename=str(f));check(True,'Python syntax '+f.name)
    for f in sorted((ROOT/'app/src/main').rglob('*.xml')):
        ET.parse(f);check(True,'XML '+f.relative_to(ROOT).as_posix())
    manifest=ET.parse(ROOT/'app/src/main/AndroidManifest.xml').getroot()
    perms={x.attrib[NS+'name'] for x in manifest.findall('uses-permission')}
    check(perms=={'android.permission.INTERNET','android.permission.RECORD_AUDIO','android.permission.VIBRATE',
        'android.permission.FOREGROUND_SERVICE','android.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION','android.permission.FOREGROUND_SERVICE_DATA_SYNC','android.permission.ACCESS_NETWORK_STATE','android.permission.POST_NOTIFICATIONS'},
        'Only declared network/microphone/haptics and private capture/resource foreground permissions')
    service=next(x for x in manifest.findall('application/service') if x.attrib[NS+'name']=='.ime.ModularImeService')
    check(service.attrib[NS+'permission']=='android.permission.BIND_INPUT_METHOD','IME protected by BIND_INPUT_METHOD')
    app=manifest.find('application');check(app.attrib[NS+'usesCleartextTraffic']=='false','Manifest rejects cleartext traffic');check(app.attrib[NS+'allowBackup']=='false','Backup disabled')
    capture=next(x for x in app.findall('service') if x.attrib[NS+'name']=='.ai.ScreenCaptureService')
    check(capture.attrib[NS+'exported']=='false' and capture.attrib[NS+'foregroundServiceType']=='mediaProjection',
        'Capture service is private and restricted to media projection')
    downloads=next(x for x in app.findall('service') if x.attrib[NS+'name']=='.resources.ResourceDownloadService')
    check(downloads.attrib[NS+'exported']=='false' and downloads.attrib[NS+'foregroundServiceType']=='dataSync',
        'Explicit resource transfers use a private dataSync foreground service')
    resource_lock=json.loads((ROOT/'third_party/resource-downloads.lock.json').read_text(encoding='utf-8'))
    resource_manifest=json.loads((ROOT/'app/src/main/assets/resource-downloads.json').read_text(encoding='utf-8'))
    check(resource_lock==resource_manifest,'Shipped resource manifest matches the reviewed source lock')
    for item in resource_manifest['files']:
        check(bool(re.fullmatch('[a-f0-9]{64}',item['sha256'])) and item['bytes']>0 and len(item['sources'])>=2,
            'Resource has pinned digest/size and fallback sources '+item['id'])
    capture_activity=next(x for x in app.findall('activity') if x.attrib[NS+'name']=='.ai.ScreenCaptureActivity')
    check(capture_activity.attrib[NS+'exported']=='false','Screen capture authorization activity is not exported')
    accessibility=next(x for x in app.findall('service') if x.attrib[NS+'name']=='.ai.AccessibilityCaptureService')
    check(accessibility.attrib[NS+'permission']=='android.permission.BIND_ACCESSIBILITY_SERVICE',
        'Accessibility screenshot service is protected by the system binding permission')
    relay=next(x for x in app.findall('service') if x.attrib[NS+'name']=='.ai.AccessibilityCaptureRelayService')
    check(accessibility.attrib[NS+'process']==':capture' and relay.attrib[NS+'process']==':capture' and relay.attrib[NS+'exported']=='false',
        'Screenshot process is separate and its app IPC relay is not exported')
    access_config=ET.parse(ROOT/'app/src/main/res/xml/accessibility_capture.xml').getroot()
    form_access=next(x for x in app.findall('service') if x.attrib[NS+'name']=='.agent.FormAccessibilityService')
    form_config=ET.parse(ROOT/'app/src/main/res/xml/accessibility_form.xml').getroot()
    check(form_access.attrib[NS+'permission']=='android.permission.BIND_ACCESSIBILITY_SERVICE' and
        form_config.attrib[NS+'canRetrieveWindowContent']=='true' and form_config.attrib[NS+'canPerformGestures']=='false' and
        form_config.attrib[NS+'canRequestFilterKeyEvents']=='false','Form access requires a separate system opt-in and cannot filter keys or perform gestures')
    form_source=(ROOT/'app/src/main/java/me/djyx/modularime/agent/FormAccessibilityService.kt').read_text(encoding='utf-8')
    check('eventTypes=0' in form_source and 'ACTION_SET_TEXT' not in form_source and 'ACTION_CLICK' not in form_source and 'File(' not in form_source,
        'Form service is on-demand and only focuses fields; it does not write host text, click submit or persist a tree')
    check(access_config.attrib[NS+'canTakeScreenshot']=='true' and all(access_config.attrib[NS+key]=='false' for key in ['canRetrieveWindowContent','canRequestFilterKeyEvents','canPerformGestures']) and NS+'accessibilityEventTypes' not in access_config.attrib,
        'Accessibility capability is screenshot-only, without content/key/event/gesture access')
    for node in list(app.findall('activity'))+list(app.findall('service')):
        name=node.attrib[NS+'name'].removeprefix('.');check((ROOT/'app/src/main/java/me/djyx/modularime'/Path(name.replace('.','/')+'.kt')).is_file(),'Manifest class '+name)
    lock=json.loads((ROOT/'third_party/dependencies.lock.json').read_text(encoding='utf-8'))
    check(len(lock['archives'])==8,'Eight pinned source archives including Octagram')
    for dep in lock['archives']:
        check(bool(re.fullmatch(r'[a-f0-9]{64}',dep['sha256'])) and dep['url'].startswith('https://'),'Pinned HTTPS SHA256 '+dep['name'])
    schemas=ROOT/'app/src/main/assets/rime'
    for name in ['modular_zh','modular_t9']:
        ordinary=(schemas/(name+'.schema.yaml')).read_text(encoding='utf-8');private=(schemas/(name+'_private.schema.yaml')).read_text(encoding='utf-8')
        check('enable_user_dict: true' in ordinary,'Learning schema '+name)
        for schema in [ordinary,private]:
            check('max_homophones: 8' in schema and 'language: wanxiang-lts-zh-hans' in schema and 'contextual_suggestions: false' in schema,'Local grammar without post-commit suggestion takeover '+name)
        check('enable_user_dict: false' in private,'Private schema disables user dict '+name)
    java=ROOT/'app/src/main/java/me/djyx/modularime'
    ai=(java/'ai/CompletionClient.kt').read_text(encoding='utf-8')
    check('followRedirects(false)' in ai and 'followSslRedirects(false)' in ai,'AI refuses cross-host redirects')
    check('BoundedLines(stream,eventLimit)' in ai and 'SseDecoder(maxEventChars=eventLimit)' in ai and
          'receivedBytes>responseLimit' in ai,'SSE line, event and cumulative response caps used in production')
    check(bool(re.search(r'base\.scheme\s*!=\s*"https"',ai)),'AI validates HTTPS before issuing a request')
    check('choice.optString("finish_reason") != "stop"' in ai and 'stopped && result != null' in ai,
        'AI requires normal finish and a validated result before adoption')
    check('if (current(job)) emit(event)' in ai and 'job.terminal' in ai,
        'AI queued callbacks revalidate job ownership at delivery')
    supplied=re.search(r'val suppliedText\s*=\s*listOf\(([^)]*)\)',ai)
    check(supplied is not None and {x.strip() for x in supplied.group(1).split(',')}==
        {'work.context','work.input','work.domainKeywords','work.rawSpelling','work.instruction','work.afterContext','work.documentContext'} and
        'suppliedText.any(TextSafety::looksSecret)' in ai and 'TextSafety.looksSecret(suppliedText.joinToString(""))' in ai,
        'AI scans all supplied fields and their boundaries before network transmission')
    check('AiContracts.boundedText(full.toString(), work.maxChars,work.task==Task.WRITE)' in ai,
        'AI final text uses the shared Unicode and output-limit validator')
    check('work.profile==Profile.VOICE_WRITE&&work.task!=Task.WRITE' in ai,
          'Extended voice budget cannot be used by other AI tasks')
    check('else AiContracts.MAX_RESULT_CHARS' in ai and 'AiContracts.MAX_WRITE_CHARS' in ai and
          'work.maxTokens !in 1..AiContracts.MAX_REQUEST_TOKENS' in ai,
          'Writing and other AI tasks retain explicit Unicode and request safety boundaries')
    prefs=(java/'data/AppPrefs.kt').read_text(encoding='utf-8')
    check('fun flag(key:String,default:Boolean=false)' in prefs and 'it==pkg && it.isNotEmpty()' in prefs,
        'Network consent defaults off and application consent uses exact nonempty package names')
    service=(java/'ime/ModularImeService.kt').read_text(encoding='utf-8')
    check('!viewVisible' in service and 'gate.accepts(s)' in service,'AI visibility and revision guards present')
    service_code=re.sub(r'/\*.*?\*/|//[^\n]*','',service,flags=re.S)
    check('InputMethodService' in service_code and 'WebView' not in service_code,'IME remains a native InputMethodService')
    root=(java/'ui/KeyboardRoot.kt').read_text(encoding='utf-8');check('dp(42)' in root,'Candidate slot explicitly fixed at 42dp')
    check('assets/english.txt' not in service and 'assets.open("english.txt")' in service,'Real bundled English lexicon read')
    for f in (ROOT/'app/src/main').rglob('*'):
        if f.is_file() and f.suffix in ('.kt','.xml','.yaml','.cpp'):
            text=f.read_text(encoding='utf-8');check(not bool(re.search(r'(?<![A-Za-z])sk-[A-Za-z0-9_]{20,}',text)),'No embedded API key '+f.name)
    print(f'RESULT: {checks} static assertions passed. Android build and runtime NOT checked.')
if __name__=='__main__':main()
