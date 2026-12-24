import time, json, os
os.environ['HF_HUB_DISABLE_TELEMETRY']='1'
import torch; torch.set_num_threads(4)
from gliner2.auto import AutoExtractor as GLiNER2
from common import *
t=time.time(); model=GLiNER2.from_pretrained('fastino/gliner2.5-small-v1'); print('load',round(time.time()-t,1),'s', sum(p.numel() for p in model.parameters())/1e6,'M')
YES={'person_detail':'a fact about another person','birthday':"another person's birthday or anniversary",'event':'an upcoming plan or event for another person','gift':'something another person would like to have or try','keep_in_touch':'the writer misses someone or has not seen them in a while'}
LAB={'person_detail':'news about someone else','birthday':"someone else's birthday",'event':"someone else's upcoming plans",'gift':'gift idea','keep_in_touch':'missing someone'}
NO={'person_detail':'only about the writer','birthday':'no birthday or anniversary','event':'nothing coming up for anyone else','gift':'no gift idea','keep_in_touch':'nobody is missed'}
def conf(res,task):
    r=res[task]; r=r if isinstance(r,list) else [r]
    return {x['label']:float(x['confidence']) for x in r}
out={}; texts=[c['text'] for c in CASES]
def multi(name,labels,inv):
    t=time.time(); sch={'topics':{'labels':labels,'multi_label':True,'cls_threshold':0.0}}
    for c in CASES:
        d=conf(model.classify_text(c['text'],sch,include_confidence=True),'topics')
        for lab,r in inv.items(): out.setdefault(c['id'],{})[f'{name}:{r}']=d.get(lab,0.0)
    print(name,round((time.time()-t)/len(CASES)*1000),'ms an entry')
print(model.classify_text(texts[0],{'topics':{'labels':{LAB[r]:YES[r] for r in R},'multi_label':True,'cls_threshold':0.0}},include_confidence=True))
multi('short',[LAB[r] for r in R]+['everyday life'],{LAB[r]:r for r in R})
multi('described',{**{LAB[r]:YES[r] for r in R},'everyday life':"the writer's own day"},{LAB[r]:r for r in R})
multi('long',[YES[r] for r in R]+["the writer's own day"],{YES[r]:r for r in R})
t=time.time()
sch={r:{'labels':[YES[r],NO[r]]  ,'multi_label':True,'cls_threshold':0.0} for r in R}
for c in CASES:
    res=model.classify_text(c['text'],sch,include_confidence=True)
    for r in R:
        d=conf(res,r); y,n=d.get(YES[r],0),d.get(NO[r],0); out[c['id']][f'yesno:{r}']=y/(y+n+1e-9)
print('yesno',round((time.time()-t)/len(CASES)*1000),'ms an entry')
json.dump(out,open('gliner.json','w'))
