#!/bin/sh
# Git pre-commit hook: the fast checks only (a few seconds with a warm Gradle daemon).
#   - BannedCallsTest: source scans for the calls CLAUDE.md bans (Matrix4.set axes, acos, world +Y)
#   - .claude/guard-rules examples, when the global guard hook is installed
# The full suite still runs in ./gradlew build. It checks the working tree, not only what is staged.
# Install (once per clone; worktrees share it):
#   ln -sf ../../scripts/precommit.sh "$(git rev-parse --git-common-dir)/hooks/pre-commit"
set -e
cd "$(git rev-parse --show-toplevel)"
./gradlew --console=plain :core:test --tests relicrider.BannedCallsTest
guard="$HOME/.claude/hooks/guard.py"
if [ -x "$guard" ]; then "$guard" --test .claude/guard-rules; fi
