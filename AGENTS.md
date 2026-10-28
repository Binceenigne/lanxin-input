# Engineering guardrails

- Read docs/STATUS.md before claiming a capability is complete. Design v0.3 is the visual baseline, not proof that every feature exists.
- Maintain docs/index.md and docs/design.md after structural/UI changes.
- Preserve bare keys, separate preedit/AI ghosts and the fixed local candidate slot. No WebView replacing the IME.
- All host writes go through CommitController. Ordered Rime commits and strict AI revisions have DIFFERENT invalidation semantics.
- Never use sample candidates or fabricated STT/ink output in production. A missing engine/model must produce an honest state.
- Default network off; per-app consent; privacy gate on passwords/no-learning/numeric/private fields. No input/key/audio logging.
- Do not disable checksums to make fetching pass. Do not commit SDKs, caches, models with unclear rights, API keys or signing keys.
- Tests: core and static checks first; then full Android/native compilation and real-device tests. Record what actually ran.
- Do not rewrite native application code into an HTML demo. Do not claim a build succeeded based on syntax parsing.
