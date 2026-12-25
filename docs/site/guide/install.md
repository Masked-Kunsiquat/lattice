# Install and update

Lattice needs **Android 8.0 or newer**. It isn't on Google Play: you download it from GitHub.

## Install

1. On your phone, open the [latest release](https://github.com/Masked-Kunsiquat/lattice/releases/latest).
2. Under **Assets**, download `lattice-<version>.apk`.
3. Open the file. Android asks whether your browser may install apps. Allow it, then install.

## Check the download

You don't have to do this, but it shows that the file was signed by the same person as every earlier release.

Every release is signed with one key. Its certificate has this SHA-256 digest:

```text
0830747097e7851bee464bc0ed0f073c1312c3d0e26ae0ec6f166ea0bacaf0c7
```

With Android's build tools on a computer:

```bash
apksigner verify --print-certs lattice-<version>.apk
```

The line `Signer #1 certificate SHA-256 digest` must match.

After the first install, Android does this check for you: it refuses an update signed with a different key.

## Update

Install a newer release the same way, over the one you have. Your journal stays.

!!! warning "Don't uninstall to update"
    Uninstalling Lattice deletes your journal. If an update won't install, see [Troubleshooting](troubleshooting.md#an-update-wont-install).

!!! warning "Version 0.4.0 can't be undone"
    Version 0.4.0 changes how the journal is stored. Once you've opened your journal with it, an older version can't open it. [Export a backup](backups.md#export-a-backup) just before you update.

## Permissions

| Permission | Why |
|---|---|
| Notifications | Reminders. Android 13 and newer ask you first. |
| Run at startup | To set your reminders again after a restart. |
| Keep the phone awake, foreground service | Added by Android's background work library, which runs reminders and automatic backups. |
| AICore service | To use Gemini Nano, on phones that have it, for [suggestions](suggestions.md). |

There is no internet permission. See [Privacy and security](../privacy.md).
