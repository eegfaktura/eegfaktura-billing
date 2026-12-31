# CHANGELOG snippets

A pull request does not edit `CHANGELOG.md`. It adds its entry here as **one file per pull request**, named after
its branch with `/` replaced by `-` (branch `fix/mail-retry` → `fix-mail-retry.md`). Parallel pull requests then
never change the same lines, so they do not conflict.

The file holds [Keep a Changelog](https://keepachangelog.com/) sections with the bullets directly below, in the
style of `CHANGELOG.md`:

```markdown
### Fixed
- **Short summary of the change** (platform#123): what changes for operation or the callers.

### Changed (contract with eegfaktura-admin)
- **…**
```

No `#` or `##` headings and no code fences in a snippet: the release script stops on them.

The release folds every file here, plus any entry written directly under `## [Unreleased]`, into the version block
`## [X.Y.Z] – <date>` of `CHANGELOG.md` and deletes the files (this README stays). Commits that change only
`CHANGELOG.md` and `changelog.d/` (release pull requests) run no checks and build no image.
