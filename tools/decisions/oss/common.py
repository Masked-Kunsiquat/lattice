import importlib.util, json, pathlib
T=pathlib.Path('C:/Users/blain/StudioProjects/lattice-154/tools/decisions')
s=importlib.util.spec_from_file_location('score',T/'score.py'); m=importlib.util.module_from_spec(s); s.loader.exec_module(m)
CASES=json.loads((T.parents[1]/'app/src/debug/assets/decisions/round8.json').read_text(encoding='utf-8'))['cases']
R=['person_detail','birthday','event','gift','keep_in_touch']; P=R[0]
half=lambda n:[c for c in CASES if n in('all',c['set'])]
