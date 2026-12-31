# Encrypted (locked) folders: the format

Version 1, since 0.1.0-beta13. This page is the reference for both programs: the phone's side is `core/.../Locked.kt`, the computer's is [LilyPad Notes Desktop](https://github.com/vipemee/lilypad-notes-desktop), in its own repository since 0.1.0-beta18.

Both are tested with the same vectors: `core/src/test/resources/bridge/vectors.json`, and `phone.json`, a message of the phone to that computer. LilyPad Notes Desktop has its own copy of the two files. **Both copies must be the same**: a change of the format is made here first, then in both repositories together.

Text is UTF-8; `b64u` is base64url without padding; `HMAC` is HMAC-SHA256.

## Keys
- **Master key**: 32 random bytes, made on the phone with the first locked folder, kept in the Android Keystore's care, never on the server.
- **Recovery key**: the master key itself and 3 bytes of `SHA-256("lilypad recovery" || master)`, in base 32 (`0-9 A-Z` without `I L O U`), 56 letters.
- **Folder key** = `HMAC(master, "lilypad folder" || salt)`. The salt is 4 bytes counting how many times folders were locked, then 12 random ones: a folder that is unlocked and locked again has a new key.
- From the folder key K: contents `HMAC(K, "lilypad content")`, names `HMAC(K, "lilypad names")`, name tags `HMAC(K, "lilypad name tags")`, id = first 8 bytes, in hexadecimal, of `HMAC(K, "lilypad id")`.

## In the notes folder
Only folders at the top of the notes folder are locked. The folder keeps its own name; everything below is encrypted.

- `lilypad-locked.json`: `{ "v": 1, "salt": b64u, "id": …, "about": … }`. Once unlocked it also holds `"unlocked": b64u(HMAC(K, "lilypad unlocked"))`, which only who has the key can write.
- A file or folder name: `b64u(iv || AES-256-CTR(names key, iv, name)) + ".lilypad"`, with `iv` = first 16 bytes of `HMAC(name tags key, name)`. The same name always gives the same result; opening checks the iv. A name has 169 bytes at most.
- A file's content: `"LPL1" || nonce (12) || AES-256-GCM(contents key, nonce, content, aad = "LPL1")`.

## What the server still sees
The name of the locked folder, how many files and folders are in it and how they are nested, their sizes, the length of their names, when they change, and that two names in different folders of it are the same. It can put back an older version of a file, or swap two files of a folder: neither is detected. It cannot read, nor make up a file or a name.

Readable copies from before the locking stay in `LilyPad/trash`, in Murena's deleted files and in its file versions until the user empties them. Notes that a group shares are encrypted for the group on their way; each member's copy is encrypted with that member's own key.

## Rules
- What the phone knows is what counts. A folder it knows as locked is never written in plain text, whatever the server shows. A missing marker is written again; an older one (lower count) is not believed.
- A folder locked with a key the phone does not have is neither read nor written.
- Readable files found in a locked folder are encrypted when it is listed, checked in place, and only then moved to the trash. Hidden files (`.obsidian`) are left alone, and stay readable. Files that are too large or have too long a name stay readable, and the user is told.
- If the keys cannot be read on the phone, nothing is synced at all.
- Pins (`LilyPad/state.json`) and the places of shared folders (`LilyPad/shares.json`) name what is in a locked folder by its encrypted names.

## Pairing a computer
1. The computer makes a P-256 key pair and a 16-byte secret, kept by the system's key store, and shows `lilypad://computer?v=1&id=<hex 16 bytes>&k=<b64u public key, 65 bytes>&s=<b64u secret>&n=<name>` as a QR code.
2. The phone shows six digits, also shown by the computer: `HMAC(secret, "lilypad code" || id || k)`, first 4 bytes, modulo 1 000 000. It goes on only when the user says they are the same ("Matches"). The code is read under "Associated device", in the menu of LilyPad Notes, or by a camera app that opens the link.
3. Once paired, at once, then at each change, the phone writes `LilyPad/bridges/<id>.json` = `{ "v": 1, "epk", "ct" }`: a new P-256 key, `key = HMAC(HMAC(secret, ECDH), "lilypad bridge keys" || epk || k || 0x01)`, and `ct` = nonce and AES-256-GCM of the text, aad `"lilypad bridge " || id`. The text is `{ "notes": <notes folder>, "folders": { <name>: { "id", "key" } } }`, or `{ "unpaired": true }`. `folders` is empty when no folder is encrypted yet.

The server never sees the secret: it can neither read nor forge the message. The computer gets the keys of the folders, not the master key. Unpairing asks the computer to forget them; it cannot force it.

LilyPad Notes Desktop signs in to the account by itself, with its own app password: unpairing does not take that away. After a theft, remove that app password on the Murena website, then unlock and lock the folders again.
