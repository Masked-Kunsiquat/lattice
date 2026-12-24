import time, numpy as np, os
os.environ['HF_HUB_DISABLE_TELEMETRY']='1'
from huggingface_hub import hf_hub_download as dl
import onnxruntime as ort
from tokenizers import Tokenizer
from common import *
rid='Snowflake/snowflake-arctic-embed-xs'; o=ort.SessionOptions(); o.intra_op_num_threads=4
S=ort.InferenceSession(dl(rid,'onnx/model_int8.onnx'),o); tok=Tokenizer.from_file(dl(rid,'tokenizer.json')); tok.enable_truncation(512); tok.no_padding()
need={i.name for i in S.get_inputs()}; X=[]; ms=[]
for c in CASES:
    t=time.time(); e=tok.encode(c['text']); f={'input_ids':e.ids,'attention_mask':e.attention_mask,'token_type_ids':e.type_ids}
    h=S.run(None,{k:np.array([v],dtype=np.int64) for k,v in f.items() if k in need})[0][0]; v=h[0]; mean=h.mean(0)
    X.append(np.concatenate([v/np.linalg.norm(v),mean/np.linalg.norm(mean)])); ms.append((time.time()-t)*1000)
np.save('arctic.npy',np.array(X)); print('arctic',np.array(X).shape,'median ms',round(float(np.median(ms)),1))
