---
name: graphify
description: Refresh and query the local code-only graphify graph (no LLM)
---

# Workflow: graphify

Follow AGENTS.md section 11. Code-only; never run LLM-backed extraction without asking the user.

1. Refresh: `GRAPHIFY_BACKEND=none graphify update .` from the repository root.
2. Query: `graphify query "<question>" --budget 800`, `graphify path "<A>" "<B>"`, `graphify explain "<X>"`.
3. Full code-only rebuild only if the user asks: `GRAPHIFY_BACKEND=none graphify extract . --code-only --cargo && GRAPHIFY_BACKEND=none graphify cluster-only . --no-label`.
