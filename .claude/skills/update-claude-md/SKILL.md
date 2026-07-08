---
name: update-claude-md
description: Update the project's CLAUDE.md with architecture, convention, or domain insights discovered during the current session. Use when the user learns something new about the codebase, corrects an outdated CLAUDE.md entry, or says "remember this for next time".
---

## When to use

Use this skill when the user asks to:
- Add a project insight, convention, or gotcha to `CLAUDE.md`.
- Correct an outdated or wrong fact in `CLAUDE.md`.
- Capture something from the current session that future sessions should know.

## Steps

1. **Identify the insight** from the current conversation or the code you just worked on.
2. **Read `CLAUDE.md`** at `./photoStorageApp/.claude/CLAUDE.md` (relative to the project root).
3. **Update or add a section:**
   - If the insight corrects an existing fact, update that line/section.
   - If it is a new pattern, add a concise bullet or subsection in the most relevant existing section (e.g., Domain Notes, Code Conventions, Project Structure).
   - If no relevant section exists, add a new clearly-titled section.
4. **Keep it concise.** `CLAUDE.md` is a quick-reference, not a design doc. Avoid large code dumps; describe the pattern and point to the key file(s).
5. **Preserve style.** Match the existing bullet style, indentation, and tone.
6. **Verify the project still builds.** If the session also changed production code, run:
   - `./gradlew build --console=plain --quiet`
   - `./gradlew test --console=plain --quiet`

## What to capture

Good candidates for `CLAUDE.md`:
- Architecture patterns or package responsibilities.
- Common pitfalls (e.g., a sealed class controls behavior, not just a helper).
- Outdated dependencies or tools that differ from what the code actually uses.
- Domain-specific rules (e.g., local-presence checks, view-mode semantics).

Do **not** capture:
- One-off debugging steps.
- Information already obvious from the file tree.
- Personal preferences unrelated to the codebase.
