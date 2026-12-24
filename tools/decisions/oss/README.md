Open models tried as a fallback for phones without Nano, on round 8's entries (2026-12-24).
In a Python 3.11 environment with `gliner2[local]==2.2.2 onnxruntime tokenizers scikit-learn huggingface_hub`:
`python arctic_run.py`, `python gliner_run.py` (writes gliner.json), then `python judge.py`.
`common.py` holds an absolute path to this worktree. Results: issue #154.
