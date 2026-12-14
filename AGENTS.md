# AGENTS.md

Instructions for AI agents (and the humans directing them) contributing to shrink4j.

**Read order:** this file (how to work) → `README.md` (public status and scope) → `docs/` (benchmarks, wire format, compatibility). If a request conflicts with these, stop and ask before proceeding. Do not silently expand scope or skip the verification gate.

This file does not repeat the roadmap or public scope. `README.md` and `docs/` are the source of truth for what is implemented and what is guaranteed. The active milestone plan is maintained outside the repository; ask the maintainer before starting non-trivial work.

## Commands

Run from the repository root, always through the wrapper:

```bash
./mvnw -B clean verify     # required gate: compile + tests + Spotless check
./mvnw -B test             # fast feedback while working
./mvnw spotless:apply      # format before finishing
./mvnw -B dependency:tree  # confirm dependency scopes when pom.xml changes
```

On Windows use `mvnw.cmd`. Do not assume a globally installed Maven or JDK; the wrapper and `maven.compiler.release` define the build.

## Non-negotiable quality bar

1. **`./mvnw -B clean verify` must pass.** A change is not done because the code “looks right” or because a narrower command passed.
2. **Zero runtime dependencies.** Test/benchmark dependencies are allowed only when necessary, must be stable releases (no `M`/`RC`/`beta`/`alpha`), and must be pinned. Ask before adding any dependency or Maven plugin.
3. **Lossless means bit-exact.** For `double`, compare `Double.doubleToRawLongBits(original)` with `Double.doubleToRawLongBits(decoded)`. `==`, epsilon comparisons, and canonicalizing conversions are not acceptable in correctness tests. NaN payloads, infinities, `-0.0`, and subnormals must survive.
4. **Public API and wire-format compatibility are contracts.** Do not change a public signature, encoded byte layout, codec id, or version without explicit approval. A format change requires a version bump, updated header tests/golden vectors, and documentation.
5. **Tests are part of the product.** Never delete, disable, weaken, or skip a test to make a build pass. Never compare the implementation under test with itself to derive an expected value.
6. **Decoders treat input as hostile.** Malformed bytes must fail with a documented exception, never with `ArrayIndexOutOfBoundsException`, `OutOfMemoryError`, an infinite loop, or silently wrong values.
7. **No unverified claims.** Do not claim performance, compatibility, or correctness without a command result, benchmark, or reference check to back it up.

## Before you start

- Inspect the current state first: relevant source, tests, and docs, and `git status`. Never overwrite, revert, or delete uncommitted work.
- Restate the task and its acceptance criteria in one or two sentences. For anything beyond a trivial edit, write a short plan: files to touch, tests to add, edge cases, and how success will be verified.
- For new behavior, work test-first: add a failing test that demonstrates the gap, then implement, then refactor.
- For bug fixes, reproduce the bug with a test before changing code.
- For algorithm work, read the primary source (paper/spec/reference) before implementing. Cite the section in comments/Javadoc when behavior is non-obvious or deviates.
- Ask before making a decision that affects the public API, wire format, dependencies, build configuration, or project scope.

## Implementation rules

- Make small, focused changes. One logical change per commit/PR; do not mix refactoring with behavior changes.
- Prefer the standard library. No speculative dependencies, utilities, or frameworks.
- Keep the public API minimal. Use clear names, `final` where it communicates intent, and immutable fields where practical.
- Public classes and methods need Javadoc: purpose, parameters, return values, thrown exceptions, and any format/thread-safety notes.
- Validate caller errors at public boundaries: `null` or illegal arguments → `IllegalArgumentException`. Malformed encoded bytes → `CorruptDataException`. Do not use one for the other.
- Do not silently swallow errors, truncate values, or fall back to lossy behavior. If a condition cannot be handled, fail explicitly.
- Avoid shared mutable state. Do not claim thread-safety without documentation and evidence; the default assumption is that instances are not safe to share unless stated otherwise.
- Keep `.internal` out of public signatures. Internal code may change without notice; public packages are the compatibility surface.
- Follow the existing style: 4-space indentation, LF endings, UTF-8, Spotless `google-java-format` AOSP. No wildcard imports, no unrelated reformatting.
- No premature optimization. Correctness first; optimize only with a benchmark that demonstrates the need and measures the result.

## Testing rules

Every behavior change needs tests. At minimum, consider:

- empty input, one element, two elements;
- minimum/maximum values, overflow and wraparound, `-0.0`, NaN payloads, infinities, subnormals;
- exact boundaries and one step outside each boundary;
- invalid arguments, truncated input, corrupted headers, trailing bytes, implausible counts;
- randomized tests with a fixed seed and a failure message that includes the seed and inputs.

Test quality requirements:

- Use an independent oracle, known-answer vector, or documented property. Do not compute the expected result with the code being tested.
- Round-trip tests are necessary but not sufficient; add targeted tests for each branch and boundary.
- Tests must be deterministic, fast, and free of network access, sleeps, and environment assumptions.
- Corruption tests must assert the specific documented exception, not just “any exception”.
- Keep test package structure aligned with source packages.
- Coverage is a diagnostic, not a goal. A green suite with weak assertions is a failure.

## Definition of done

Before reporting completion, all of the following must be true:

- [ ] New/updated tests cover the change, including failure paths.
- [ ] `./mvnw spotless:apply` has been run.
- [ ] `./mvnw -B clean verify` passes, and the result is quoted in the report.
- [ ] `pom.xml` was not changed without a reason; if it was, `dependency:tree` confirms runtime scope is unchanged.
- [ ] Public API, Javadoc, README, and `docs/` are updated where behavior changed.
- [ ] No `target/`, IDE files, local configuration, secrets, or generated artifacts are staged.
- [ ] Limitations, trade-offs, and anything not verified are stated explicitly.

If any item cannot be completed, say so and explain why. “Done” without evidence is not acceptable.

## Git and workspace hygiene

- Do not commit, amend, tag, push, or open a PR unless explicitly asked.
- Never rewrite history or force-push.
- Do not reformat or delete files unrelated to the task.
- Keep diffs reviewable; avoid drive-by cleanups.
- If you discover pre-existing broken state (failing tests, inconsistent docs), report it instead of silently fixing it as part of an unrelated change.

## Reviews and collaboration

- Review against the stated contract and the primary source, not personal preference.
- Lead with defects and risks; include file/line references, severity, and a concrete failing input where possible.
- When reviewing, ask “what input breaks this?” rather than “does this look reasonable?”.
- When delegating to subagents or parallel workers, give each a clear, non-overlapping scope and verify their output yourself before accepting it.
- If requirements are ambiguous or two reasonable interpretations exist, ask before implementing.

## Reporting completion

Keep the final report short and factual:

```text
Summary:
- <what changed and why>

Verification:
- ./mvnw -B clean verify — <pass/fail, test counts>
- <any additional check, e.g. dependency:tree or benchmark>

Risks / follow-ups:
- <known limitation or none>
```

## Anti-patterns

Do not:

- expand scope or skip a required verification gate because the next task “seems easy”;
- add a runtime dependency, new build plugin, or speculative abstraction;
- weaken assertions, delete tests, or mock away the behavior under test;
- use `==` for floating-point correctness or rely on decimal formatting round-trips;
- assume encoded data is valid, trusted, or bounded in size;
- claim byte-compatibility with a reference implementation without actually checking it;
- optimize without numbers, or cherry-pick benchmark results;
- copy reference implementation code without verifying the license and adding attribution;
- hide failures, fabricate command output, or report an unrun test as passing;
- commit unrelated changes together or leave the worktree dirty with build artifacts.
