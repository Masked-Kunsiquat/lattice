# Privacy and security

## Nothing leaves your phone by itself

- **No internet permission.** Android won't let Lattice open a connection. The project's automatic checks look for this on every change.
- **No account, no ads, no analytics, no crash reports.**
- **Suggestions run on the phone.** They use Gemini Nano through an Android system service, and are off until you [turn them on](guide/suggestions.md).

Your journal leaves the app only when you export it, share an encrypted backup, choose a backup folder, save files from a Daylio import, or [encrypt your backups](guide/backups.md#encrypt-your-backups), which lets Android carry them (below). What happens to those files is up to you and the app that stores them.

## How it's protected

| What | How |
|---|---|
| Journal | An encrypted database (SQLCipher) |
| Photos | Each file encrypted with AES-256-GCM. Location and camera details are removed. |
| Keys | Random, made on your phone, and locked with a key in Android's Keystore |
| Backups, if you [encrypt them](guide/backups.md#encrypt-your-backups) | The [age](https://github.com/FiloSottile/age) format, opened by your password or recovery code. The phone keeps neither, only what it needs to encrypt |
| Lock screen | The daily digest shows a count, not names, if your phone hides sensitive notifications |

## What it doesn't protect against

- **Someone using your unlocked phone.** Lattice has no lock of its own, so anyone who can open your apps can open it. Your phone's screen lock is what protects it.
- **Backup files you didn't encrypt.** Anyone who has one can read it. [Encrypting them](guide/backups.md#encrypt-your-backups) is off until you turn it on.
- **A phone that's been tampered with.** An app can't protect itself from an attacker who controls the whole phone.

## What Android's backup takes

Only encrypted backups, and only if you [turned encryption on](guide/backups.md#encrypt-your-backups). Android can then bring one along when you move to a new phone, and puts one in your Google account if your phone backs up to Google. They open with your password or your recovery code, which Lattice never stores, so neither Google nor anyone who gets into your account can read your journal. They can see that you use Lattice, the day the backup was made, whether it has photos, and its size.

Without encryption, Lattice makes nothing for Android to take. One exception: an encrypted backup that came along from another phone stays until a new one takes its place, even if you start with an empty journal. The journal itself, your photos and your settings always stay out: their keys can't leave your phone, so a copy could never be opened.

Turning encryption off deletes the ones made on this phone. A copy already in your Google account may stay there until you delete it, in your Google account or your phone's backup settings. It stays encrypted.

## Check it yourself

Lattice's code is [public](https://github.com/Masked-Kunsiquat/lattice). To list what a release may do, with Android's build tools:

```bash
aapt2 dump permissions lattice-<version>.apk
```

There should be no `android.permission.INTERNET`. You can also [check who signed the file](guide/install.md#check-the-download).
