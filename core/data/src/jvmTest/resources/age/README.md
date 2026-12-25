# Test files for encrypted backups (#195)

- `cctv-testkit.zip`: the age test vectors of [C2SP/CCTV](https://github.com/C2SP/CCTV/tree/main/age), commit `b88c4b206254ac543df240097e0f1fcc6a664821` (2026-11-01), unchanged, all in one zip. Their license (0BSD, CC0 or Unlicense) allows a copy without attribution.
- `made-by-age.zip`: an encrypted backup put together with the official `age` 1.4.0, never with Lattice. Password `correct horse battery staple`, recovery code `7K3M-9QXT-2VBH-WN5R-C8JD-P4GF`, and the text `made by the official age` as its data. It must open in every later version.
