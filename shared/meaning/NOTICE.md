# GTE small

`src/androidMain/assets/meaning/gte-small-q8.onnx` is [thenlper/gte-small](https://huggingface.co/thenlper/gte-small) (MIT License), as
converted to ONNX with 8-bit numbers by [Xenova/gte-small](https://huggingface.co/Xenova/gte-small) (`onnx/model_int8.onnx`); `vocab.txt` is
its word list. Neither is changed.

It is run by ONNX Runtime (MIT License). Keep that below 1.29: from there on its Android library brings in the internet permission.
