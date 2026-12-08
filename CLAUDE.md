@AGENTS.md

## Claude Code specifics
- `/graphify` and graph queries follow AGENTS.md section 11 (code-only, no LLM extraction).
- Superpowers skills and plans are bound by AGENTS.md section 12; AGENTS.md wins on conflict.
- Reply to the user in Turkish; write code, comments and repository files in English.
- Standing user instruction (2026-12-04): after every code-changing update, commit without asking and install the debug build on the Android emulator on the user's computer (`./gradlew :app:installDebug`, package `org.kde.plasmawave.debug`). Do not ask for confirmation each time. Builds and installs run on the user's machine, where the Android toolchain lives; the cloud container has no Android SDK.

## graphify

This project has a knowledge graph at graphify-out/ with god nodes, community structure, and cross-file relationships.

Rules:
- When graphify-out/graph.json exists, run `graphify query "<question>"` before your first grep, search or source-file read for a codebase question, and put this rule in every subagent prompt that explores code. Read raw files only for lines the graph or an earlier read already located. Use `graphify path "<A>" "<B>"` for relationships and `graphify explain "<concept>"` for focused concepts. When the answer is under a Markdown heading, `graphify section "<heading>"` prints that section's text, so the .md need not be opened. These return a scoped subgraph, usually much smaller than GRAPH_REPORT.md or raw grep output.
- If graphify-out/wiki/index.md exists, use it for broad navigation instead of raw source browsing.
- Read graphify-out/GRAPH_REPORT.md only for broad architecture review or when query/path/explain do not surface enough context.
- After modifying code, run `graphify update .` to keep the graph current (AST-only, no API cost).
