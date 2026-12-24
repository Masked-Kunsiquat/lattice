import json, os, warnings, numpy as np; warnings.filterwarnings('ignore')
from common import *
from sklearn.linear_model import LogisticRegression
from sklearn.model_selection import StratifiedKFold, cross_val_predict
dev,test=half('dev'),half('test'); ix={c['id']:i for i,c in enumerate(CASES)}
J=lambda t:t[0]/max(1,t[0]+t[1])-t[2]/max(1,t[2]+t[3])
def report(name,rows,pred):
    right=[set(c['want'])<=pred(c)<=set(c['want'])|set(c['ok']) for c in rows]; n=sum(right)
    print(f"{name}: whole entry right {n}/{len(rows)} {m.wilson(n,len(rows))}")
    for r in R: print(m.line(r,m.tally([(c,None) for c in rows],r,lambda c,_:r in pred(c))))
def tune(score,rows):
    """Per route: cut-off and gate (needs the person score) that are best on these rows."""
    cfg={}
    for r in R:
        gates=[-1] if r==P else [-1]+[q/20 for q in range(1,16)]
        cfg[r]=max(((t/50,g) for t in range(1,50) for g in gates),key=lambda x:(J(m.tally([(c,None) for c in rows],r,lambda c,_:score(c,r)>=x[0] and (score(c,P)>=x[1] or '@' in c['text']))),-abs(x[0]-.5)))
    return cfg
use=lambda score,cfg:lambda c:{r for r,(t,g) in cfg.items() if score(c,r)>=t and (r==P or score(c,P)>=g or '@' in c['text'])}
# Arctic: one small classifier per route, trained on dev only; its settings and cut-offs come from cross-validation inside dev.
X=np.load('arctic.npy'); D=[ix[c['id']] for c in dev]; pr={}; cv={}
for r in R:
    keep=[i for i in D if r not in CASES[i]['ok']]; y=np.array([r in CASES[i]['want'] for i in keep],int); best=None
    for C in (.3,1,3,10,30,100):
        mk=lambda:LogisticRegression(C=C,class_weight='balanced',max_iter=2000)
        p=cross_val_predict(mk(),X[keep],y,cv=StratifiedKFold(5,shuffle=True,random_state=0),method='predict_proba')[:,1]
        ll=-np.mean(y*np.log(p+1e-9)+(1-y)*np.log(1-p+1e-9))
        if best is None or ll<best[0]: best=(ll,C,p)
    clf=LogisticRegression(C=best[1],class_weight='balanced',max_iter=2000).fit(X[keep],y)
    pr[r]=clf.predict_proba(X)[:,1]; cv[r]=pr[r].copy(); cv[r][keep]=best[2]
A=lambda c,r:pr[r][ix[c['id']]]; Acv=lambda c,r:cv[r][ix[c['id']]]
cfg=tune(Acv,dev); report('Arctic + classifier, TEST half',test,use(A,cfg))
if os.path.exists('gliner.json'):
    G=json.load(open('gliner.json')); sets=['short','described','long','yesno']; pick={}
    for r in R:
        for f in sets:
            s=lambda c,q,f=f:G[c['id']][f'{f}:{q}']; k=tune(s,dev)[r]
            j=J(m.tally([(c,None) for c in dev],r,lambda c,_:s(c,r)>=k[0] and (r==P or s(c,P)>=k[1] or '@' in c['text'])))
            print(f'   dev {r:14} {f:10} cut {k[0]:.2f} gate {k[1]:.2f} score {j:.2f}')
            if r not in pick or j>pick[r][0]: pick[r]=(j,f)
    S=lambda c,r:G[c['id']][f'{pick[r][1]}:{r}']; cfg=tune(S,dev)
    print({r:v[1] for r,v in pick.items()}); report('GLiNER2.5 small, dev half',dev,use(S,cfg)); report('GLiNER2.5 small, TEST half',test,use(S,cfg))
