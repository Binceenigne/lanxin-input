"""Local, optional OCR of the opt-in synthetic keyboard audit (never uploads images).

Run in a separate QA environment with rapidocr_onnxruntime, Pillow and numpy.
OCR is evidence extraction, not ground truth; inspect uncertain/merged/clipped boxes.
"""
from __future__ import annotations
import argparse
import json
import os
from pathlib import Path
import time

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('folder',type=Path)
    parser.add_argument('--output',required=True,type=Path)
    parser.add_argument('--full',action='store_true',help='Also detect every visible text box (slower; may merge candidates)')
    parser.add_argument('--badge-template',type=Path,help='Optional captured blue correction badge; exclude its icon from OCR text')
    parser.add_argument('--resume',action='store_true',help='Append newly collected fixed cases to the same profile')
    args=parser.parse_args()
    os.environ['OMP_NUM_THREADS']='1'
    os.environ['OPENBLAS_NUM_THREADS']='1'
    import cv2
    cv2.setNumThreads(1)
    from rapidocr_onnxruntime import RapidOCR
    from PIL import Image
    import numpy as np
    ocr=RapidOCR(intra_op_num_threads=1,inter_op_num_threads=1)
    def blue_mask(pixels):
        return (pixels[:,:,2]>170)&(pixels[:,:,0]<140)&(pixels[:,:,1]>60)&(pixels[:,:,1]<185)
    badge=blue_mask(np.asarray(Image.open(args.badge_template).convert('RGB'))).astype('uint8') if args.badge_template else None
    args.output.parent.mkdir(parents=True,exist_ok=True)
    seen={}
    if args.output.exists():
        if not args.resume:raise SystemExit('Refusing to overwrite OCR evidence')
        for line in args.output.read_text(encoding='utf-8').splitlines():
            old=json.loads(line);seen[old['case']['id']]=(old['case'],old['engine'],old['profile'])
    count=0;began=time.monotonic()
    with args.output.open('a' if args.resume else 'w',encoding='utf-8') as out:
        for results in sorted(args.folder.glob('results-*.jsonl')):
            raw_results=results.read_text(encoding='utf-8')
            lines=raw_results.splitlines()
            # The separate collector may snapshot a still-running fixed-corpus batch.
            # Retry an incomplete final append on --resume, never invent its result.
            if not raw_results.endswith('\n'):lines=lines[:-1]
            for line in lines:
                row=json.loads(line);case=row['case']
                if case['id'] in seen:
                    if seen[case['id']]!=(case,row['engine'],row['profile']):raise ValueError('Resume profile/corpus mismatch')
                    continue
                if case.get('mode') not in {'ZH26','ZH9','EN26'}:raise ValueError('Expected a supported synthetic keyboard mode')
                path=args.folder/(case['id']+'.png')
                pixels=np.asarray(Image.open(path).convert('RGB'))
                texts,_=ocr(str(path)) if args.full else (None,None)
                boxes=[]
                for box,text,confidence in texts or []:
                    x0=max(0,int(min(x[0] for x in box)));x1=min(pixels.shape[1],int(max(x[0] for x in box))+1)
                    y0=max(0,int(min(x[1] for x in box)));y1=min(pixels.shape[0],int(max(x[1] for x in box))+1)
                    part=pixels[y0:y1,x0:x1].astype('int16')
                    blue=int(((part[:,:,2]>170)&(part[:,:,0]<140)&(part[:,:,1]>60)&(part[:,:,1]<185)).sum())
                    boxes.append(dict(text=text,confidence=float(confidence),rect=[x0,y0,x1,y1],bluePixels=blue))
                # Isolate the actual blue first label BEFORE recognition. Generic OCR
                # often merges adjacent candidates and emoji into the same text box.
                # The known geometry/skin is part of the evidence calibration.
                mask=blue_mask(pixels)
                mask[:150]=False;mask[250:]=False
                badge_rect=None
                if badge is not None:
                    scores=cv2.matchTemplate(mask[150:250,:970].astype('uint8'),badge,cv2.TM_CCOEFF_NORMED)
                    _,score,_,point=cv2.minMaxLoc(scores)
                    if score>.97:
                        bx,by=point;badge_rect=[bx,by+150,bx+badge.shape[1],by+150+badge.shape[0]]
                        mask[:,max(0,bx-2):]=False
                cols=np.flatnonzero(mask.sum(axis=0)>2);rect=None;first=None
                if len(cols) and cols[0]<160:
                    end=next((i for i in range(1,len(cols)) if cols[i]-cols[i-1]>30),len(cols))
                    xx0=int(cols[0]);xx1=int(cols[end-1])+1
                    yy=np.flatnonzero(mask[:,xx0:xx1].any(axis=1))
                    rect=[max(0,xx0-10),max(0,int(yy[0])-8),min(pixels.shape[1],xx1+10),min(pixels.shape[0],int(yy[-1])+9)]
                    x0,y0,x1,y1=rect
                    found,_=ocr(pixels[y0:y1,x0:x1,::-1],use_det=False,use_cls=False)
                    if found:first=found[0]
                preedit,_=ocr(pixels[55:140,20:920,::-1],use_det=False,use_cls=False)
                candidate_boxes=[b for b in boxes if (b['rect'][1]+b['rect'][3])/2>=150]
                row['ocr']=dict(boxes=boxes,top1=first[0] if first else None,
                    confidence=float(first[1]) if first else None,top1Rect=rect,
                    correctionBadge=badge_rect,
                    preedit=preedit[0][0] if preedit else None,
                    needsReview=not first or first[1]<.95,
                    visibleCandidates=[b['text'] for b in sorted(candidate_boxes,key=lambda b:b['rect'][0]) if b['confidence']>=.9 and b['rect'][2]<970])
                row['evidence']=str(path.name)
                out.write(json.dumps(row,ensure_ascii=False)+'\n');out.flush();count+=1
                if count%50==0:print(json.dumps(dict(processed=count,seconds=round(time.monotonic()-began,1))),flush=True)
    print(json.dumps(dict(processed=count,seconds=round(time.monotonic()-began,1))),flush=True)

if __name__=='__main__':main()
