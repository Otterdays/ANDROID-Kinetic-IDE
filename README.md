# Kinetic

**Tablet-first Android IDE** with an AI agent loop: split editor, SAF workspace, streaming tools, and the **Kinetic Syntax** UI in Jetpack Compose.

[![Platform](https://img.shields.io/badge/platform-Android-3DDC84?logo=android&logoColor=white)](https://developer.android.com/)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.3-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![Gradle](https://img.shields.io/badge/Gradle-9.4.1-02303A?logo=gradle&logoColor=white)](https://gradle.org/)
[![AGP](https://img.shields.io/badge/AGP-9.2-4285F4?logo=androidstudio&logoColor=white)](https://developer.android.com/build)
[![minSdk](https://img.shields.io/badge/minSdk-26-2E7D32)](app/build.gradle.kts)
![License](https://img.shields.io/badge/license-TBD-lightgrey)

---

## Preview

Design reference (Kinetic Syntax — `stitch_sample_1`):

<p align="center">
  <img src="stitch_sample_1/screen.png" alt="Kinetic IDE — Kinetic Syntax concept" width="720" />
</p>

<p align="center">
  <sub>Concept mock · Compose implementation lives in <code>app/</code></sub>
</p>

---

## Features (Current MVP)

| Area | What’s in the app |
|------|-------------------|
| **Workspace** | Startup gateway, recent workspaces, starter projects, SAF-backed open folder flow, inline capability banners |
| **Editor** | Multi-tab, undo/redo, autosave, find & replace, go to line, auto-indent, syntax colours for ~25 languages, word wrap, font size, symbol row for touch keyboards |
| **Agent** | Claude, Gemini, OpenAI, Grok, and OpenRouter — filterable model picker, in-app API keys, prompt enhancement, tool cards, receipts, apply/revert for file edits |
| **Search** | Text search across the workspace, tap a hit to jump to the line |
| **Layout** | Tablet split panes with collapsible sidebar, terminal and agent; bottom-bar layout on phones |
| **Tools** | `list_files`, `read_file`, `write_file`, `edit_file`, `search_files`, `create_directory`, `rename_path`, `delete_path`, `run_command` |
| **Git** | HTTPS token clone, saved auth, repo status, AI commit messages, commit, tracked-branch push |
| **Shell** | In-app workspace runner with execute, rerun, cancel, clear, and terminal/output/debug panes |
| **Trust** | App-wide Auto / Ask / Deny policies for file changes, destructive ops, and shell commands |
| **DI** | Hilt + **KSP** (AGP 9 built-in Kotlin) |

Roadmap: LSP, richer diagnostics/navigation, PTY/debugger-grade terminal work, deeper git flows,
and Rust/NDK core — see [`DOCS/claude_ide_recommendation.html`](DOCS/claude_ide_recommendation.html) and
[`DOCS/ARCHITECTURE.md`](DOCS/ARCHITECTURE.md).

## Current limits

- Clone, git, and command execution currently require shared-storage workspaces that resolve to real
  filesystem paths and usually need Android **All files access**.
- The runner uses Android-accessible `/system/bin/sh`; it is intentionally a bounded foreground
  command runner, not yet a PTY terminal or debugger host.
- Files of a few thousand lines get slow to type in, because Compose lays out the whole file on each
  keystroke. Syntax colours switch off above 50,000 characters.
- LSP, diagnostics, go-to-definition, hover, and richer project-wide navigation are still roadmap
  work.
- GitHub HTTPS push needs a PAT with **`repo`** scope (or host-equivalent write access).
- AI file edits default to **Ask** trust policy — set **Settings → File changes → Auto** for faster demos.

---

## Quick start

```bash
# 1. Secrets & SDK path
cp local.properties.example local.properties   # or copy manually on Windows
# Edit local.properties: sdk.dir=...; API keys can also be added inside the app.

# 2. Debug APK
./gradlew :app:assembleDebug
```

Windows:

```bat
copy local.properties.example local.properties
gradlew.bat :app:assembleDebug
```

Output: `app/build/outputs/apk/debug/app-debug.apk`

### 5-minute device demo (MVP happy path)

1. Install the debug APK on a tablet or emulator (API 26+).
2. On the startup screen, tap **Grant All files access** if shown.
3. **Clone repository** → pick `Downloads` → HTTPS URL + GitHub PAT (`repo` scope) → save token.
4. In the AI panel: key icon → paste API key(s) → tap the model label → filter and pick a model (providers without keys are greyed out). **OpenRouter** uses one key for many models ([quickstart](https://openrouter.ai/docs/quickstart)).
5. Ask: *“Read README.md and add `<!-- kinetic test -->` at the top.”* Approve file changes if prompted.
6. Command palette (`Ctrl+P`) → **Commit and push** → generate message → **Commit & push**.

For repos opened outside the app: command palette → **Save git credentials** before pushing.

Full ship checklist: [`DOCS/MVP_CHECKLIST.md`](DOCS/MVP_CHECKLIST.md).

---

## Requirements

| Requirement | Notes |
|-------------|--------|
| **JDK 17+** | Must be a **full JDK** (`jlink` on `PATH` / `bin`) — AGP 9 uses it for `androidJdkImage` |
| **Android SDK** | e.g. Android Studio or `sdkmanager`; `compileSdk` **36**, `targetSdk` **35** |
| **Network** | First resolve of Maven/Google artifacts |

### Cursor / VS Code and “`jlink` does not exist”

The Red Hat Java extension can run Gradle on a **bundled JRE** without `jlink`. Point it at a full JDK. The paths below
are Windows examples, so adjust them. For Gradle itself, set `JAVA_HOME`, or `org.gradle.java.home` in
`~/.gradle/gradle.properties` (not in this repo, where it breaks every other machine):

- [`.vscode/settings.json`](.vscode/settings.json) → `java.import.gradle.java.home` and `java.jdt.ls.java.home`

After changing JDK settings: **Java: Clean Java Language Server Workspace** (or reload window) and `gradlew --stop`.

**Android Studio:** **Settings → Build Tools → Gradle → Gradle JDK** → full JDK (e.g. embedded **jbr**).

---

## Stack

- **UI:** Jetpack Compose, Material 3, Compose BOM
- **Async:** Kotlin coroutines, OkHttp (SSE)
- **Build:** Gradle **9.4.1**, AGP **9.2**, built-in Kotlin, Compose compiler plugin **2.3.10**, **KSP 2.3.6**, Hilt **2.59.2**

Full table: [`DOCS/SBOM.md`](DOCS/SBOM.md)

---

## Documentation

| Doc | Purpose |
|-----|---------|
| [`DOCS/SUMMARY.md`](DOCS/SUMMARY.md) | Status, phases, quick links |
| [`DOCS/ARCHITECTURE.md`](DOCS/ARCHITECTURE.md) | Layers, modules, Mermaid |
| [`DOCS/SCRATCHPAD.md`](DOCS/SCRATCHPAD.md) | Active work & session log |
| [`DOCS/SBOM.md`](DOCS/SBOM.md) | Dependency versions |
| [`DOCS/STYLE_GUIDE.md`](DOCS/STYLE_GUIDE.md) | Code & Gradle conventions |
| [`DOCS/CHANGELOG.md`](DOCS/CHANGELOG.md) | History |
| [`DOCS/My_Thoughts.md`](DOCS/My_Thoughts.md) | Architecture decisions |

Blueprint narrative: [`DOCS/claude_ide_recommendation.html`](DOCS/claude_ide_recommendation.html) · UI tokens: [`stitch_sample_1/DESIGN.md`](stitch_sample_1/DESIGN.md)

**Repository:** [github.com/Otterdays/ANDROID-Kinetic-IDE](https://github.com/Otterdays/ANDROID-Kinetic-IDE)

---

## Contributing

Issues and PRs welcome. Match [`DOCS/STYLE_GUIDE.md`](DOCS/STYLE_GUIDE.md); keep `DOCS/` append-only per preservation headers.

---

## License

No `LICENSE` file yet — add one before redistribution.
