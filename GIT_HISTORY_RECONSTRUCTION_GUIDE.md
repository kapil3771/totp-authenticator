# Reconstructing a Git History for a Locally Developed Project

This guide explains how to turn a finished local project into a clean, chronological Git history without changing the code. It also covers how GitHub contribution attribution works and how to verify the result.

> **Retrospective history notice:** The Git history in this repository was reconstructed retrospectively. The project was developed locally before the commits were created. The commit dates represent the planned development milestones, not timestamps generated live during the original working sessions.

The guide is written for macOS and Linux. Commands use Bash/Zsh syntax and work with Git 2.35 or newer.

## 1. Understand What a Git Commit Really Is

A Git commit is an immutable object containing:

- A pointer to a **tree** object, which records the complete file hierarchy for that commit.
- Zero or more **parent** commit hashes.
- An **author** name, email, and timestamp.
- A **committer** name, email, and timestamp.
- The commit message.

Git stores objects by content hash. Two commits with the same tree can have different hashes because their metadata or parent differs. The working tree is not the history; it is a checked-out view of a tree.

Useful inspection commands:

```bash
git cat-file -p HEAD              # raw commit object
git cat-file -p HEAD^{tree}       # tree referenced by HEAD
git rev-parse HEAD^{tree}         # exact tree hash
git show --stat --oneline HEAD    # files changed by a commit
```

### Author date, committer date, and push date

| Date | Stored in the commit? | What it means |
|---|---:|---|
| Author date | Yes | When the change was authored. This is normally the date shown by GitHub for contribution attribution. |
| Committer date | Yes | When the commit object was created or last rewritten. Rebases, cherry-picks, and history reconstruction can make it different from the author date. |
| Push date | No | When the commit reached a remote. GitHub does not use the push time as the commit's author date. |

For reconstructed history, set **both** dates explicitly:

```bash
GIT_AUTHOR_DATE="2026-11-16T09:30:00+05:30" \
GIT_COMMITTER_DATE="2026-11-16T09:30:00+05:30" \
git commit -m "chore: initialize project foundation"
```

`git commit --date=...` changes only the author date. It does not change the committer date.

Use an explicit time-zone offset. This makes the intended local calendar date unambiguous even when the machine or GitHub viewer uses another time zone.

## 2. Back Up Before Rewriting Anything

Never begin with a destructive command. First confirm that the working tree is in the state you want to preserve.

```bash
git status --short --branch
git log --oneline --decorate -10
git rev-parse HEAD
git rev-parse HEAD^{tree}
```

Create a safety branch and a portable bundle:

```bash
git branch backup-pre-history-reconstruction HEAD
git bundle create ../project-pre-history.bundle --all
git bundle verify ../project-pre-history.bundle
```

The bundle contains the commits and refs needed to restore the repository even if the local branch is later rewritten. Store it outside the repository or copy it to another drive.

If the repository has a remote, record the current remote state:

```bash
git remote -v
git ls-remote origin
```

Do not force-push until that state has been backed up and the new history has been verified locally.

## 3. Recover Evidence of the Original Development Timeline

The safest history is based on real project evidence, not invented activity. Look for:

- **IntelliJ IDEA Local History:** right-click a file or folder, choose **Local History > Show History**.
- **VS Code Timeline:** open the Explorer, select a file, and use the **Timeline** view.
- **Eclipse Local History:** right-click a file and choose **Compare With > Local History**.
- **macOS Time Machine** or Linux filesystem snapshots.
- `.idea/`, `.vscode/`, backup folders, exported archives, and old build artifacts.
- Shell history, editor recent-file lists, screenshots, notes, and issue trackers.
- File modification times, with the caveat that copying files can reset them.

Record the evidence before changing files:

```bash
find . -type f -not -path './.git/*' -print0 | xargs -0 stat -f '%Sm %N' -t '%Y-%m-%d %H:%M:%S'
```

On Linux, use:

```bash
find . -type f -not -path './.git/*' -printf '%TY-%Tm-%Td %TH:%TM:%TS %p\n'
```

If exact dates cannot be recovered, choose a small set of plausible dates and document that they are retrospective. Do not create dozens of artificial commits solely to fill a calendar.

## 4. Define Logical Development Milestones

A good history follows feature dependencies. For a typical application, a useful sequence is:

1. Project initialization: build system, ignore rules, entry point, baseline configuration.
2. Core domain or algorithm: the code that has no dependency on the web or database layers.
3. Persistence and infrastructure: entities, repositories, encryption, external integrations.
4. Application services and REST API: use cases, validation, error handling, security controls.
5. User interface or client integration.
6. Automated tests: unit, integration, and security cases.
7. Documentation and release metadata.

Group files that form one coherent change. Avoid commits such as `update files`, `more changes`, or one commit per individual file. Also avoid a single giant initial commit unless the project genuinely has no separable milestones.

Before committing, list the intended files:

```bash
git status --short
git diff --stat
git diff --cached --stat
```

Choose dates within the real development window. If the project took five days over a seven-day span, use five dates rather than spreading commits over months.

## 5. Associate Commits With Your GitHub Account

GitHub attributes a commit to an account when the commit's author email is verified and associated with that account. Use the exact email from **GitHub > Settings > Emails**. The GitHub noreply address is a good choice when you do not want to publish a personal address.

Set the local repository identity:

```bash
git config user.name "Your Name"
git config user.email "YOUR_GITHUB_EMAIL_OR_NOREPLY_ADDRESS"
git config --get user.name
git config --get user.email
```

Check which addresses GitHub knows about, if the GitHub CLI is authenticated:

```bash
gh api user/emails --jq '.[].email'
```

Set the same email as the author and committer for each reconstructed commit. In this guide, the explicit `GIT_AUTHOR_DATE` and `GIT_COMMITTER_DATE` environment variables do not change the configured identity.

## 6. Reconstruct History Safely

There are two cases. Use the one that matches the repository.

### Case A: The repository has no commits yet

If the project is only a working directory, initialize Git directly. Back up the folder first if it is valuable.

```bash
cd /path/to/project
git init
git config user.name "Your Name"
git config user.email "YOUR_GITHUB_EMAIL_OR_NOREPLY_ADDRESS"
```

Then stage and commit the first milestone. Repeat the pattern for each milestone:

```bash
git add pom.xml mvnw mvnw.cmd .mvn .gitignore .editorconfig src/main/java/com/example/Application.java
GIT_AUTHOR_DATE="2026-11-16T09:30:00+05:30" \
GIT_COMMITTER_DATE="2026-11-16T09:30:00+05:30" \
git commit -m "chore: initialize project foundation"
```

### Case B: The repository already has commits

Do not reset or delete the current branch first. Rebuild in a separate clone, verify the final tree, and only then replace the branch.

```bash
git clone --no-local /path/to/project /tmp/project-history-work
cd /tmp/project-history-work
git status --short --branch
git log --oneline --decorate -5
```

Create an orphan branch. `--orphan` creates a branch with no parent commits while leaving the files in the working tree until you remove them.

```bash
git switch --orphan reconstructed
git rm -rf .
```

Now copy or restore the files that belong to the first milestone. If the original history is available in the clone, retrieve a file without checking out its old commit:

```bash
mkdir -p src/main/java/com/example
git show origin/main:src/main/java/com/example/Application.java > src/main/java/com/example/Application.java
```

Commit each milestone with both dates:

```bash
git add .
GIT_AUTHOR_DATE="2026-11-16T09:30:00+05:30" \
GIT_COMMITTER_DATE="2026-11-16T09:30:00+05:30" \
git commit -m "chore: initialize project foundation"
```

Repeat with the next set of files. Keep the final working tree identical to the original except for files that are intentionally added, such as this guide.

When all commits exist, verify that the reconstructed tree matches the original. This command for a Maven/Spring Boot project compares everything except the newly added guide:

```bash
git diff --stat backup-pre-history-reconstruction HEAD -- . ':(exclude)GIT_HISTORY_RECONSTRUCTION_GUIDE.md'
git diff --quiet backup-pre-history-reconstruction HEAD -- . ':(exclude)GIT_HISTORY_RECONSTRUCTION_GUIDE.md'
```

If the second command exits with status `0`, the tracked code and documentation are identical. For a project where the guide is the only addition, an equivalent tree comparison is:

```bash
git rev-parse backup-pre-history-reconstruction^{tree}
git rev-parse HEAD^{tree}
```

The tree hashes will differ when any file, including the guide, is added. Use the `git diff` check when a file is intentionally added.

### Replace the old branch locally

After verification, move the reconstructed branch onto `main` in the temporary clone:

```bash
git branch -M main
```

If the reconstructed work was created in a separate clone, fetch it into the original repository only after the tests pass:

```bash
cd /path/to/project
git fetch /tmp/project-history-work main:reconstructed-main
git diff --stat backup-pre-history-reconstruction reconstructed-main -- . ':(exclude)GIT_HISTORY_RECONSTRUCTION_GUIDE.md'
```

Do not force-push yet. First inspect the log and confirm that the commit dates, messages, author email, and file grouping are correct.

## 7. Verify Dates, Identities, and Content

Inspect the complete log:

```bash
git log --format='%h | author=%ad | committer=%cd | %an <%ae> | %s' --date=iso-strict
```

Inspect raw metadata for one commit:

```bash
git show --no-patch --format=raw <commit-hash>
```

Check a compact contribution-oriented view:

```bash
git log --format='%ad %h %s' --date=format:'%Y-%m-%d' --reverse
```

Verify that no commit is empty or meaningless:

```bash
git log --oneline --stat
```

Run the project's test suite before publishing:

```bash
./mvnw clean verify
```

For other stacks, replace this with the project's normal build and test command.

Verify the working tree and final differences:

```bash
git status --short --branch
git diff --check
git diff --stat backup-pre-history-reconstruction HEAD
```

## 8. Publish and Verify the Remote

Publishing an already-pushed rewritten branch requires a force-push. This is destructive to the remote branch history, so obtain explicit approval and keep the backup bundle.

```bash
git push --force-with-lease origin main
```

`--force-with-lease` is safer than `--force` because it refuses the push if the remote branch changed since the last fetch. Fetch first if necessary:

```bash
git fetch origin
git push --force-with-lease origin main
```

Verify the remote branch:

```bash
git ls-remote origin refs/heads/main
git fetch origin
git log --format='%h %ad %an <%ae> %s' --date=iso-strict origin/main
```

Open the repository on GitHub and inspect the **Commits** page. Confirm that the dates and authorship appear as expected. The local and remote hashes should match after the push.

## 9. GitHub Contribution Graph Rules

GitHub's contribution calendar is a separate feature from Git history. Official behavior includes:

- Commits count when they are on the repository's **default branch** or on `gh-pages`.
- The commit must be associated with the GitHub account through its author email.
- For private repositories, contributions must be enabled in the profile's contribution settings to appear.
- GitHub can take up to 24 hours to update the contribution calendar after a push or history rewrite.
- Contribution counts can temporarily be stale after a force-push because GitHub caches repository and contribution data.

Useful official references:

- GitHub Docs: Viewing contributions on your profile  
  <https://docs.github.com/en/account-and-profile/setting-up-and-managing-your-github-profile/managing-contribution-graphs/viewing-contributions-on-your-profile>
- GitHub Docs: Why contributions are not showing up  
  <https://docs.github.com/en/account-and-profile/setting-up-and-managing-your-github-profile/managing-contribution-graphs/viewing-contributions-on-your-profile#why-contributions-are-not-showing-up>
- GitHub Docs: Changing your commit email address  
  <https://docs.github.com/en/account-and-profile/setting-up-and-managing-your-github-profile/managing-contribution-graphs/changing-your-commit-email>
- Git reference: `git-commit` dates  
  <https://git-scm.com/docs/git-commit>
- Pro Git: Git internals  
  <https://git-scm.com/book/en/v2/Git-Internals-Git-Objects>

### Contribution troubleshooting checklist

If commits do not appear on the profile:

1. Confirm the commit is on the default branch: `git branch --show-current` and `git ls-remote origin refs/heads/main`.
2. Confirm the author email with `git log -1 --format='%an <%ae>'`.
3. Confirm that email is verified and attached to the GitHub account.
4. Confirm the commit date is inside the intended calendar window: `git log --format='%ad' --date=iso-strict`.
5. Confirm the repository is public, or enable private contribution visibility for the account.
6. Wait up to 24 hours before assuming attribution failed.
7. Fetch again and compare local and remote hashes.
8. If a force-push is involved, allow GitHub time to invalidate cached contribution data.

Do not manufacture unrelated commits only to increase a contribution count. A reconstructed history should represent real project milestones.

## 10. Restore the Original Repository

If the reconstruction is wrong, restore from the safety branch:

```bash
git switch main
git reset --hard backup-pre-history-reconstruction
```

Or restore from the bundle in a clean directory:

```bash
mkdir /tmp/project-restored
cd /tmp/project-restored
git clone /path/to/project-pre-history.bundle restored
cd restored
git log --oneline --decorate -5
```

If the rewritten history was already pushed, restoring the remote also requires an explicitly approved force-push:

```bash
git push --force-with-lease origin main
```

Before doing that, verify the restored tree and run the test suite again.

## 11. Suggested Workflow Summary

```bash
# 1. Inspect and back up
git status --short --branch
git branch backup-pre-history-reconstruction HEAD
git bundle create ../project-pre-history.bundle --all

# 2. Rebuild in isolation
git clone --no-local /path/to/project /tmp/project-history-work
cd /tmp/project-history-work
git switch --orphan reconstructed
git rm -rf .

# 3. Add one coherent milestone at a time
git add <files-for-milestone>
GIT_AUTHOR_DATE="2026-11-16T09:30:00+05:30" \
GIT_COMMITTER_DATE="2026-11-16T09:30:00+05:30" \
git commit -m "chore: initialize project foundation"

# 4. Verify before replacing any branch
git log --format='%h %ad %cd %an <%ae> %s' --date=iso-strict
git diff --stat backup-pre-history-reconstruction HEAD
./mvnw clean verify

# 5. Publish only after approval
git branch -M main
git push --force-with-lease origin main
```

The final history should be understandable without external explanation: every commit should have a clear purpose, a realistic date, the correct author, and a tree that preserves the project's working state.
