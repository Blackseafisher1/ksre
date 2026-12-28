# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at http://mozilla.org/MPL/2.0/.
#
# Open this game's save folder in the platform file manager.
# Android: the folder is exposed by FolderDocumentsProvider (see
# android-provider/) in the system DocumentsUI (third-party file
# managers generally delegate to it for provider roots), so players
# can copy saves in and out there. Desktop: opens config.savedir
# with the OS opener.
# No-op on iOS/web (no folder-opening API); the button is hidden
# there in screens.rpy.

init -10 python:

    import subprocess as _subprocess
    import sys as _sys

    def open_saves_folder():
        if renpy.ios or renpy.emscripten:
            return
        if not renpy.android:
            try:
                savedir = config.savedir
                if _sys.platform.startswith("win"):
                    import os as _os
                    _os.startfile(savedir)
                elif _sys.platform == "darwin":
                    _subprocess.Popen(["open", savedir])
                else:
                    _subprocess.Popen(["xdg-open", savedir])
            except Exception as e:
                renpy.display.log.write("open_saves_folder (desktop) failed: {}".format(e))
                renpy.notify("Open save folder failed: {}".format(e))
            return
        try:
            from jnius import autoclass, cast
            activity = autoclass("org.renpy.android.PythonSDLActivity").mActivity
            context = cast("android.content.Context", activity)
            Intent = autoclass("android.content.Intent")
            DocumentsContract = autoclass("android.provider.DocumentsContract")
            authority = context.getPackageName() + ".documents"

            doc_uri = DocumentsContract.buildDocumentUri(authority, "root")
            root_uri = DocumentsContract.buildRootUri(authority, "ksre_saves")

            def make_intent(uri, mime, component=None, category=True, initial=False):
                intent = Intent(Intent.ACTION_VIEW)
                intent.setDataAndType(uri, mime)
                if category:
                    intent.addCategory(Intent.CATEGORY_DEFAULT)
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                                | Intent.FLAG_GRANT_READ_URI_PERMISSION
                                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                if initial:
                    try:
                        intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, root_uri)
                    except Exception:
                        pass
                if component is not None:
                    ComponentName = autoclass("android.content.ComponentName")
                    intent.setComponent(ComponentName(component[0], component[1]))
                return intent

            files_activity = ("com.google.android.documentsui",
                              "com.android.documentsui.files.FilesActivity")
            # Generic root VIEW first: Android resolves it to the
            # system DocumentsUI (via the usual "open with" chooser
            # on first use) and navigates straight into our root.
            # Explicit-component attempts only open the file manager
            # at its last location on some ROMs, so they are fallbacks.
            attempts = [
                make_intent(root_uri, "vnd.android.document/root",
                            category=False),
                make_intent(doc_uri, "vnd.android.document/directory",
                            files_activity, initial=True),
                make_intent(root_uri, "vnd.android.document/root",
                            files_activity, initial=True),
                make_intent(doc_uri, "vnd.android.document/directory"),
            ]
            last_error = None
            for intent in attempts:
                try:
                    activity.startActivity(intent)
                    return
                except Exception as e:
                    last_error = e
            renpy.display.log.write("open_saves_folder: all intents failed: {}".format(last_error))
            renpy.notify("Open save folder failed: {}".format(last_error))
        except Exception as e:
            renpy.display.log.write("open_saves_folder failed: {}".format(e))
            renpy.notify("Open save folder failed: {}".format(e))
