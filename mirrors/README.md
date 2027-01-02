# Unmodified upstream model mirror

This directory mirrors the exact, unmodified Apache-2.0 model archives needed for the built-in
English/Persian speech packs (`en-ru-uk`, `fa`, `vad`, `tinylid`, `tinypar`) and the
Persian↔English TinyTranslate packs (`core`, `en`, `fa`, `en_in`, `en_out`, `fa_in`, `fa_out`).
Each file is byte-identical to the upstream pinned revision (SHA-256 gzip hashes match
`catalog/tinyasr-catalog.json` / `catalog/tinytranslate-catalog.json` and the remote update manifest).

- Upstream speech models: `TelegramMessenger/TinyASR` @ `0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239`
  (originally hosted on HuggingFace, credited in `NOTICE`).
- Upstream translation models: `dkaraush/tinytranslate` @ `7a5531ca12c0712394664dd7dc9f94d888c9a6c5`
  (originally hosted on `raw.githubusercontent.com/dkaraush/tinytranslate`, Apache-2.0).

Nava tries the official upstream URLs first and falls back to this mirror (direct GitHub raw and public
GitHub raw proxies) when the official hosts are unreachable; every download is still verified against
the catalog SHA-256 (gzip and raw) before installation. This is not a replacement for the upstream
projects' licenses or attribution.
