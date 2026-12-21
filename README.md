# Forge updates

What the Forge app reads to update itself in place. `latest.json` names the newest version, its APK and the APK's SHA-256.
From 2.5.0, every APK here is signed with Forge's new permanent key (certificate SHA-256 `57:A2:2C:A1:…:B4:33`).
Android installs 2.5.x over 2.4.9 or older only after uninstalling the old Forge; signing in with Google brings synced
data back. Later versions signed with the same key install over 2.5.0 in place.
This branch is replaced with each new version.
