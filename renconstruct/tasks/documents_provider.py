# Installs FolderDocumentsProvider into the Ren'Py instance used
# for the Android build: copies the provider source into the
# renpyandroid module and adds the <provider> declaration (with
# KSRE meta-data) to the manifest template RAPT generates the app
# manifest from. Android only; no-op when android_apk is not built.
#
# NOTE: this mutates the throwaway renutil SDK instance (prototype,
# project copy and manifest template) at build time. That instance
# is a disposable build cache owned by renutil/CI, never committed;
# the in-repo sources under android-provider/ remain the source of
# truth. The manifest insertion is idempotent (skipped when the
# provider is already declared), so repeated builds on a cached
# instance do not duplicate entries.

import os
import shutil


PROVIDER_CLASS = "org.renpy.android.FolderDocumentsProvider"
PROVIDER_REL_PATH = os.path.join(
    "android-provider", "java", "org", "renpy", "android",
    "FolderDocumentsProvider.java")

PROVIDER_MANIFEST_ENTRY = """
    <provider
        android:name="org.renpy.android.FolderDocumentsProvider"
        android:authorities="{{ config.package }}.documents"
        android:exported="true"
        android:grantUriPermissions="true"
        android:permission="android.permission.MANAGE_DOCUMENTS">
        <intent-filter>
            <action android:name="android.content.action.DOCUMENTS_PROVIDER" />
        </intent-filter>
        <meta-data
            android:name="org.renpy.android.FOLDER_PROVIDER_TITLE"
            android:value="KSRE app files" />
        <meta-data
            android:name="org.renpy.android.FOLDER_PROVIDER_SUMMARY"
            android:value="Katawa Shoujo: Re-Engineered save files and data" />
        <meta-data
            android:name="org.renpy.android.FOLDER_PROVIDER_ROOT_ID"
            android:value="ksre_saves" />
    </provider>
"""


class DocumentsProviderTask:
    def __init__(self, config, input_dir, output_dir, renpy_path, registry):
        self.config = config
        self.input_dir = input_dir
        self.output_dir = output_dir
        self.renpy_path = renpy_path
        self.registry = registry

    def pre_build(self, on_builds):
        if "android_apk" not in on_builds:
            return

        src = os.path.join(self.input_dir, PROVIDER_REL_PATH)
        if not os.path.isfile(src):
            raise RuntimeError("DocumentsProvider source not found: {}".format(src))

        java_rel = os.path.join(
            "renpyandroid", "src", "main", "java", "org", "renpy", "android",
            "FolderDocumentsProvider.java")

        # Prototype is what fresh RAPT projects are generated from;
        # the project copy is what an already-configured build uses.
        for base in ("rapt/prototype", "rapt/project"):
            dest_dir = os.path.join(self.renpy_path, base, os.path.dirname(java_rel))
            if os.path.isdir(os.path.join(self.renpy_path, base)):
                os.makedirs(dest_dir, exist_ok=True)
                shutil.copyfile(src, os.path.join(dest_dir, "FolderDocumentsProvider.java"))
                print("DocumentsProvider: installed source into {}".format(dest_dir))

        # Manifest template is rendered into the app manifest at
        # configure time; insert after the existing fileprovider.
        template = os.path.join(
            self.renpy_path, "rapt", "templates", "app-AndroidManifest.xml")
        if os.path.isfile(template):
            with open(template, "r") as f:
                content = f.read()
            if PROVIDER_CLASS not in content:
                # Anchor on </application>: unambiguous, regardless of
                # existing <provider> elements/comments/order.
                marker = "</application>"
                idx = content.find(marker)
                if idx == -1:
                    raise RuntimeError(
                        "DocumentsProvider: no </application> marker in {}".format(template))
                content = content[:idx] + PROVIDER_MANIFEST_ENTRY + "\n  " + content[idx:]
                with open(template, "w") as f:
                    f.write(content)
                print("DocumentsProvider: added manifest entry to {}".format(template))
