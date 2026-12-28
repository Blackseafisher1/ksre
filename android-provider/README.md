# Android DocumentsProvider (KSRE saves)

Exposes the game's save directory to the Android Storage Access
Framework, so players can copy save files in and out with any file
manager (system Files, Material Files, ...). No in-game import/export
flow is involved: Ren'Py's save-location scan picks up copied-in
`.save` files automatically.

## Files

- `java/org/renpy/android/FolderDocumentsProvider.java` — generic,
  framework-only (no AndroidX) `DocumentsProvider` implementation.
  All `DocumentsProvider` boilerplate (roots, listing, open,
  create, delete, docId mapping, path-traversal guard) lives here;
  games only configure manifest meta-data (see below). For KSRE it
  serves the whole external files directory
  (`/sdcard/Android/data/<package>/files`) as root `ksre_saves`, so
  the Ren'Py `saves` folder appears as a single copyable unit.
- `provider-manifest.xml` — `<provider>` entry to merge into the app
  manifest. Authority is `<applicationId>.documents`.

## Build integration

The provider class must be compiled into the APK and declared in
the manifest. With RAPT (stock Ren'Py Android packaging):

1. Copy `FolderDocumentsProvider.java` into the `org.renpy.android`
   package of the `renpyandroid` module
   (`rapt/prototype/renpyandroid/src/main/java/org/renpy/android/`
   in the Ren'Py SDK, or the corresponding `rapt/project/` copy).
2. Add the `<provider>` entry from `provider-manifest.xml` to the
   app manifest template (`rapt/templates/app-AndroidManifest.xml`),
   replacing `${applicationId}` with `{{ config.package }}` (RAPT's
   Jinja placeholder, as used by the existing fileprovider entry).
   Title/summary/root-id/scope are configured via the meta-data
   entries in that snippet — no Java changes needed per game.

For KSRE CI this needs to happen at build time (custom renconstruct
task or patch task applying both changes to the Ren'Py instance
renutil provides), since CI downloads a stock RAPT per build.

## In-game entry point

`game/save_folder.rpy` provides `open_saves_folder()`, which opens
the system file manager at the `KSRE saves` root via `ACTION_VIEW`.
`game/screens.rpy` (file_slots screen) shows an "Open save folder"
button plus a hint for Android builds only.

## Notes

- Copying `persistent`/`security_keys.txt` between installs: Ren'Py
  verifies savetoken signatures. Copying the whole saves folder
  (including `security_keys.txt`) preserves trust; copied-in foreign
  saves trigger Ren'Py's standard unknown-token prompt on first load.
- This does not help users whose installed build predates this
  change (the provider only exists in builds that ship it), but it
  makes all future saves accessible without trusting the game to
  implement its own transfer UI.
