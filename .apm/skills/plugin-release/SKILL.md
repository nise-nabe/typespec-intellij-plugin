---
name: plugin-release
description: >-
  Cut a release of the TypeSpec IntelliJ plugin: bump plugin/build.gradle.kts,
  update CHANGELOG.md, verify and build TypeSpecPlugin-<version>.zip, publish it
  as a GitHub Release asset, and update the custom IntelliJ plugin registry.
  Use when the user asks to release, tag a version, publish a plugin ZIP, or
  update the plugin registry entry.
---

# Plugin release

Releases are manual but use GitHub Releases and the custom IntelliJ plugin
registry. There is no automated release workflow, Marketplace publishing, or
plugin signing. The release commit normally lands through a PR before tagging.

## 1. Prepare the release branch

1. Choose the next version from `CHANGELOG.md` impact (`x.y.z`).
2. Create a release branch from current `main`.
3. Bump `version = "x.y.z"` in `plugin/build.gradle.kts`.
4. Update `CHANGELOG.md`:
   - Keep a fresh empty `## [Unreleased]` section at the top.
   - Move the previous unreleased entries under `## [x.y.z] - YYYY-MM-DD`.
   - The section header must exactly match `project.version`; the changelog
     Gradle plugin renders that section into `changeNotes`.

## 2. Verify and build the ZIP

```bash
./gradlew --non-interactive build
./gradlew --non-interactive :plugin:buildPlugin
```

Output:

```text
plugin/build/distributions/TypeSpecPlugin-<version>.zip
```

Inspect the packaged `META-INF/plugin.xml` before publishing. Verify at least:

- `<version>` equals the release version
- `<id>` is `com.example.typespec`
- `<idea-version since-build="...">` matches the value that should go into the registry

## 3. Merge the release preparation

Open a normal PR for the version/changelog change. Merge it only after explicit
user approval. The tag should point at the resulting `main` merge commit, not at
an unmerged branch.

## 4. Tag and publish the GitHub Release

After merging and pulling `main`:

```bash
git tag v<x.y.z> <main-merge-commit>
git push origin v<x.y.z>
gh release create v<x.y.z> \
  plugin/build/distributions/TypeSpecPlugin-<version>.zip \
  --repo nise-nabe/typespec-intellij-plugin \
  --title v<x.y.z> \
  --notes-file <release-notes-file> \
  --prerelease
```

Use the changelog section as release notes. `--prerelease` is the current 0.x
convention; omit it only when the user asks for a stable release. Confirm the
asset URL has the shape:

```text
https://github.com/nise-nabe/typespec-intellij-plugin/releases/download/v<x.y.z>/TypeSpecPlugin-<version>.zip
```

## 5. Update the custom IntelliJ plugin registry

In `nise-nabe/intellij-plugin-registries`:

1. Add or update the `com.example.typespec` entry in `registry.json`.
2. Use the GitHub Release asset URL as `url`.
3. Use the packaged plugin XML `since-build` as `sinceBuild` (`262.0` for 0.3.0).
4. Run:

   ```bash
   python3 scripts/generate.py
   python3 scripts/validate.py --check-urls
   python3 scripts/generate.py --check
   ```

5. Commit `registry.json` and `site/updatePlugins.xml` together, open/merge the
   registry PR, wait for Pages deployment, and verify:

   ```text
   https://nise-nabe.github.io/intellij-plugin-registries/updatePlugins.xml
   ```

## Not configured (do not assume)

- JetBrains Marketplace publishing (`publishPlugin`)
- Plugin signing (`signPlugin`)
- Automated CI release job
- Automatic registry update job
