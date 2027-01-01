# GitNote

Android note-taking app (Kotlin, Jetpack Compose) where notes are plain files in a Git repository. Git operations are done by a Rust library (`git_wrapper`, based on git2/libgit2) called through JNI. Single Gradle module: `app`.

## Commands

From the repo root:

```bash
./gradlew testDebugUnitTest          # Kotlin unit tests, no native lib or device needed
./gradlew assembleDebug lintDebug    # what CI runs, in addition to the unit tests
./gradlew testDebugUnitTest --tests "io.github.wiiznokes.gitnote.RegexTest"   # one class
./gradlew connectedDebugAndroidTest  # Room DAO test, needs a device/emulator
```

From `app/src/main/rust` (see [BUILD.md](BUILD.md) for the setup):

```bash
cargo test                  # runs on the host; ignored tests need local repos or credentials
make build_install          # build for the 3 ABIs and copy the .so to app/src/main/jniLibs
make build_install DEBUG=0  # release build
just fix                    # cargo fmt + clippy --fix
```

- `jniLibs/` is git-ignored and Gradle does not build the Rust code. After any Rust change, run `make build_install`, otherwise the APK ships the old library (or crashes on `System.loadLibrary` if there is none).
- On Windows, run `make` from Git Bash, after `make unzip_openssl_prebuild` once (OpenSSL can't be built there).
- PNG, zip and the Gradle wrapper jar are in Git LFS.

## Architecture

Kotlin code is in `app/src/main/java/io/github/wiiznokes/gitnote/`.

- **DI**: no framework. `MyApp.appModule` (`AppModule.kt`) holds lazy singletons, used directly by view models and managers.
- **`manager/StorageManager.kt`**: entry point for every change to notes and folders. Each operation goes through `update()`: commit pending changes → pull → refresh DB → apply the change to DB and files → commit → push. Don't write to the DAO or the repo files from the UI layer. Pull/push failures are not fatal, they are only reported through `syncState`.
- **`manager/GitManager.kt`**: JNI declarations, and a mutex around every libgit2 call. Functions return `Result`.
- **`data/room/`**: the database is only a cache of the repo (notes, folders, FTS index) used for display and search. It is rebuilt when HEAD differs from `prefs.databaseCommit`. It uses requery's SQLite with custom functions (`rank`, `parentPath`, `fullName`) registered in `RepoDatabase.kt`.
- **`data/AppPreferences.kt`**: all settings and credentials, in DataStore. Use `get()` / `update()` in coroutines and `getAsState()` in Compose.
- **`ui/`**: `destination/` (navigation destinations, reimagined-navigation library), `screen/`, `viewmodel/`, `component/`. The editor is `viewmodel/edit/`: `TextVM` (base, undo history, save), `MarkDownVM`, `MarkdownSmartEditor` (list continuation etc.).
- **`provider/`**: Git hosting integration (GitHub only).

Rust code is in `app/src/main/rust/src/`: `lib.rs` (JNI bindings), `libgit2/` (git logic, one global `REPO`), `mime_types.rs`, `url.rs`, `key_gen.rs`.

## Gotchas

- **JNI**: signatures must match between `external fun` in `GitManager.kt` / `MimeTypeManager.kt` and `native_method!` in `lib.rs`. Errors cross the boundary as negative ints. Rust also reads `ui.model.Cred` and calls `GitManager.progressCb` by name: when renaming or moving them, update `lib.rs` and `proguard-rules.pro`.
- **Paths**: `relativePath` is relative to the repo root, without leading or trailing slash (`""` is the root folder). Create entities with `Note.new` / `NoteFolder.new`, which normalize it; debug builds assert it.
- **Equality**: `Note` and `NoteFolder` compare by `id` only, not by content.
- **Room schema change**: bump `version` in `RepoDatabase.kt` and commit the JSON generated in `app/schemas`. Migration is destructive on purpose, the cache is rebuilt.
- **Merge conflicts** are not properly handled (`libgit2/merge.rs`), this is a known limitation.
- **NDK version** is duplicated in `app/build.gradle.kts`, `rust/Makefile` (twice), `rust/NDK_VERSION` (used by CI) and `flake.nix` (currently behind, still on NDK 27). The Rust version used by CI is in `rust/RUST_VERSION`.

## Conventions

- **Strings**: user-facing text goes in `res/values/strings.xml`, with translations in `values-{cs,fr,pt-rBR,ru-rRU,uk}`. Don't translate the markdown files.
- **Supported file extensions**: one per line in `rust/supported_extensions/*.txt`. `build.rs` sorts and lowercases them, and fails on duplicates across files.
- **Dependencies**: versions are in `gradle/libs.versions.toml`.
- **Release**: bump `versionCode` and `versionName` (`YY.MM[.patch]`) in `app/build.gradle.kts` and update `CHANGELOG.md`. Publishing is done with the manual GitHub workflows `release.yml` and `nightly.yml`.
