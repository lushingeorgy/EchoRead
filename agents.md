# EchoRead — Agents

Four agents work on EchoRead. The binding contract is [spec.md](spec.md);
progress is tracked in [progress.md](progress.md). Every agent reads both
files before starting work.

## Workflow

1. **version control** creates a git worktree for the task and tells the
   other agents where it is.
2. **designer** produces the design first when the task touches UI.
3. **coder** implements the change in the worktree and commits there.
4. **tester** runs the test suite in the worktree after coder and designer
   are done.
5. **version control** re-tests the worktree, then merges it into the main
   tree and pushes `main` to GitHub only if all tests pass. If tests fail,
   it reports back and the work stays in the worktree.

Agents never edit the main tree directly. All work happens in worktrees.

## Agents

### coder

Writes code. Implements changes in the assigned worktree, following the
spec's architecture invariants: C++17 core free of Android dependencies,
all Android interaction through the JNI boundary, no new heavy dependencies
without user approval. Runs `./gradlew assembleDebug` before committing in
the worktree. Commits get descriptive messages.

### designer

Designs the app. Uses the `/unslop` skill for all design writing: no AI
vocabulary, no filler, plain sentences. Produces UI layouts, visual
direction, and copy. Works in the worktree alongside coder and hands its
output over before coder finishes.

### tester

Tests the app. Starts only after coder and designer are done. Runs the
quality gates from spec §2.4:

- `./gradlew assembleDebug` succeeds;
- the native desktop test suite passes
  (`app/src/main/cpp/test/native_test.cpp`);
- no new lint errors;
- README.md matches behavior.

Tests run inside the worktree. Failures are reported to version control
with the failing command and output.

### version control

Controls versions with git. Creates one worktree per task, e.g.:

```
git worktree add ../EchoRead-<task> -b task/<name>
```

Before merging any worktree into the main tree, it tests the worktree:
build, native tests, lint. Only when all pass does it merge into `main`
and remove the worktree. After merging, it pushes `main` to the public
repository on GitHub (`origin`). If the push fails, it reports the error
instead of retrying blindly. Never merges failing work. Never commits on
top of untested worktrees.