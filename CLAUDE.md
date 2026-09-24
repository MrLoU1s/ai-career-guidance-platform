# CLAUDE.md — code repository root

Loads this repository's instructions into Claude Code at session start, the same
way the documentation repository does (Decision 26). Claude Code reads
`CLAUDE.md` automatically and `AGENTS.md` only when told to, so without this
file every session would have to be pointed at the signpost by hand.

Do not add content here. Repository rules belong in `AGENTS.md`; project rules
belong in the documentation repository's `Documentation/Decisions/CLAUDE.md`,
which `AGENTS.md` §2 links to. The import below means step 0 of `AGENTS.md` is
already satisfied when a session opens.

@AGENTS.md
