# Agent instructions

IntelliJ Platform plugin for TypeSpec. Gradle multi-project build (`build-logic` + `core`, `lsp`, `actions`, `inspections`, `plugin`, `ui-test`).

These instructions apply to any agent environment: local IDE/CLI agents (Devin CLI, Cursor, Junie), cloud agents (Cursor Cloud, Devin Cloud), and CI.

## Verify plugin changes

1. Ensure **JDK 25** is available (`java -version`).
2. Run the standard gate (same as CI, `.github/workflows/main.yml`). With Gradle **9.6+**, always pass **`--non-interactive`** on `./gradlew` in agent / CI runs so the build never blocks on console prompts (do not patch `gradlew`; it is Gradle-managed):

   ```bash
   ./gradlew --non-interactive build
   ```

3. On failure, run scoped tests (`./gradlew --non-interactive :lsp:test`, etc.). See [docs/cloud-verification.md](docs/cloud-verification.md).
4. Summarize results against the verification matrix in [docs/lsp-capabilities.md](docs/lsp-capabilities.md).

## Agent primitives (Microsoft APM)

- Canonical repository skills live in `.apm/skills/`. APM generates `.agents/skills/`, `.agents/plugins/`, `.cursor/mcp.json`, and `.github/copilot/settings.json` during environment bootstrap; these generated files are intentionally not committed.
- Edit skills only under `.apm/skills/`. After editing, run `apm install` and commit only canonical files plus `apm.yml` / `apm.lock.yaml` changes.
- APM v0.39.1 is installed by `bash .github/scripts/install-apm.sh`. Bootstrap and validation use `apm install --frozen`; audit with `apm audit --ci`. In Devin sessions, prefix those commands with `GIT_CONFIG_GLOBAL=/dev/null` if APM rejects the session's GitHub `insteadOf` rewrite; the external Gradle plugin repository is public.

## MCP: Gradle Tooling API

The `gradle` MCP server comes from the external [`nise-nabe/gradle-tapi-mcp-server`](https://github.com/nise-nabe/gradle-tapi-mcp-server) Agent Plugin declared in `apm.yml`. APM deploys the pinned plugin to `.agents/plugins/gradle-tapi-mcp/` during bootstrap. Per-tool configuration:

| Tool | Config | Notes |
|------|--------|-------|
| Cursor | generated `.cursor/mcp.json` | Launches `.agents/plugins/gradle-tapi-mcp/scripts/run-mcp.sh` |
| GitHub Copilot | generated `.github/copilot/settings.json` | Loads the generated native plugin from `.agents/plugins/gradle-tapi-mcp/` |
| Devin | upstream Devin plugin packaging | Uses `nise-nabe/gradle-tapi-mcp-server#plugins/gradle-tapi-mcp` |
| Junie | `.junie/mcp/mcp.json` | Compatibility config; launches the generated external plugin script |
| Other agents | stdio: `bash .agents/plugins/gradle-tapi-mcp/scripts/run-mcp.sh` | Set `GRADLE_PROJECT_DIR` to the workspace root, or call `gradle_connect` with the project path |

`.cursor/install.sh` installs APM and generates the locked agent deployment. The external plugin script downloads and checksum-verifies the release JAR lazily under `~/.local/share/gradle-tapi-mcp-server/` when the MCP server starts.

Prefer token-efficient MCP workflows documented in the generated `.agents/plugins/gradle-tapi-mcp/skills/gradle-tapi-mcp/SKILL.md` (read the file even if your agent tool does not surface it as a skill):

1. `gradle_get_build_environment` for resolved Gradle/Java versions
2. `gradle_get_project_overview` for module hierarchy
3. `gradle_run_tasks` with `[":plugin:compileKotlin"]` for fast compile checks

For **`build` and `:plugin:test`**, prefer `./gradlew --non-interactive` in headless / cloud environments — IntelliJ tests are long-running and MCP clients often time out (~60s). Use `background: true` and poll `gradle_get_build_status` for MCP builds; never overlap concurrent MCP test runs. If MCP stops responding, read `.gradle/mcp-builds/<buildId>/mcp-result.json` and fall back to shell.

## Environment setup per tool

| Environment | Setup | Notes |
|-------------|-------|-------|
| Cursor Cloud | `.cursor/environment.json` → `.cursor/install.sh` | Runs automatically on VM start |
| Devin Cloud | `.devin/blueprint.yaml` (git-backed blueprint) | After changing it, sync the blueprint and rebuild the snapshot in Devin (Settings → Environment → Blueprints → Sync, or the `snapshot-setup/sync` API) |
| Local agent | Nothing required for `./gradlew` | Run `.cursor/install.sh` once if you want the `gradle` MCP server |
| CI | `.github/workflows/main.yml` | Temurin 25 + `./gradlew --non-interactive build` |

## Do not use by default in cloud / headless environments

- `:plugin:runIde` — requires a display; use `scripts/run-ide-smoke.sh` or the **Run IDE smoke** workflow instead.
- Full LSP/browser manual checklist — local IDE only.

## Optional deeper checks

| Goal | Command / workflow |
|------|-------------------|
| IDE loads with plugin | `scripts/run-ide-smoke.sh` or `.github/workflows/run-ide-smoke.yml` — plugin load needs a licensed sandbox (below); unlicensed runs only prove IDE startup |
| UI smoke via Remote Robot | `scripts/run-ui-tests-local.sh` (licensed local sandbox; CI/cloud unlicensed → feature checks skip) or `.github/workflows/run-ui-tests.yml` |

Target platform: IntelliJ IDEA **2026.2** (`262.x`), JDK **25**.

## Headless Linux environments (cloud agents)

### System prerequisites (not in the Gradle update script)

- **JDK 25** on `PATH` (`java -version` → 25). CI uses Eclipse Temurin; install via [Adoptium apt repo](https://adoptium.net/installation/linux/) (`temurin-25-jdk`) if the VM image only has JDK 21.
- **Xvfb** for sandbox IDE / UI tests: `sudo apt-get install -y xvfb`. Export `XDG_RUNTIME_DIR` (e.g. `/tmp/runtime-agent`, mode `700`) before Platform tests or `runIde` to avoid `XDG_RUNTIME_DIR is invalid` noise in test output.
- **JetBrains consent** (headless IDE): run `scripts/prepare-jetbrains-consent.sh` before `runIde` or IDE smoke (same as `scripts/run-ide-smoke.sh`).

### Standard commands

| Goal | Command |
|------|---------|
| Lint / compile / unit + headless Platform tests | `./gradlew --non-interactive build` |
| Distributable plugin ZIP | `./gradlew --non-interactive :plugin:buildPlugin` → `plugin/build/distributions/TypeSpecPlugin-*.zip` |
| Sandbox IDE with plugin | `./gradlew --non-interactive :plugin:runIde` (needs `DISPLAY` + Xvfb on Linux) |
| IDE startup smoke | `scripts/run-ide-smoke.sh` (default 900s timeout; first IDEA download can exceed this—raise `STARTUP_TIMEOUT_SECONDS` or confirm via log; see below) |

### Sandbox IDE logs (IntelliJ Platform Gradle Plugin 2.x)

Pinned IDE build is **`262.10968.63`** (IntelliJ IDEA 2026.2.3; `gradle/libs.versions.toml` → `intellij-idea`). IPGP 2.x sandboxes use a **product-version directory** (e.g. `.intellijPlatform/sandbox/plugin/IU-2026.2.3/log/idea.log`), not the build number and not always `plugin/build/idea-sandbox/.../system/log/idea.log` (Platform Gradle Plugin 1.x layout).

Discover the most recently modified `idea.log` and confirm the plugin loaded:

    IDEA_LOG="$(find .intellijPlatform/sandbox/plugin plugin/build/idea-sandbox build/idea-sandbox \
      -type f \( -path '*/log/idea.log' -o -path '*/system/log/idea.log' \) \
      -printf '%T@ %p\n' 2>/dev/null | sort -nr | head -n1 | cut -d' ' -f2-)"
    test -n "$IDEA_LOG" && grep -F "Loaded custom plugins: TypeSpec Support" "$IDEA_LOG"

`scripts/run-ide-smoke.sh` accepts `Startup completed`/`IDE started` as success and warns when `TypeSpec Support` is absent from `Loaded custom plugins`.

### Sandbox IDE licensing (unified distribution)

IntelliJ IDEA 2025.3+ ships a unified distribution: without a license the sandbox disables `com.intellij.modules.ultimate`, which cascades to NodeJS/JavaScript and to this plugin (`has dependency on 'Node.js' which cannot be loaded`). Verifying the plugin in `runIde`/`runIdeForUiTests` therefore requires a **one-time manual activation** in the sandbox IDE (Help | Manage Licenses → Activate); the key persists in `.intellijPlatform/sandbox/plugin/<ver>/config_<task>/idea.key`. Each runIde variant has its own config dir. IPGP's `subscriptionKey` property can automate this. CI and cloud agents have no license, so plugin-load and UI verification are local-only — see [docs/cloud-verification.md](docs/cloud-verification.md).

### What cloud agents do not run by default

Full TypeSpec LSP/CLI E2E needs **Node.js**, `npm install` in a sample project, and `@typespec/compiler`—see [docs/cloud-verification.md](docs/cloud-verification.md).
