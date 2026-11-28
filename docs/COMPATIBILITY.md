# Compatibility

## SDKs

- `minSdk 26`, `targetSdk 36`, `compileSdk 37`.
- Android 16 (API 36) Live Updates: `POST_PROMOTED_NOTIFICATIONS` is declared; promoted-ongoing is attempted only on API 36.1+ and only when runtime eligibility, channel importance, permission, and `hasPromotableCharacteristics()` all pass. Older/denied/ineligible devices keep the custom compact/expanded notification card.
- Android 15/16 foreground-service rules: the monitor stays `specialUse`; `dataSync` is deliberately not used. `specialUse` does not receive `Service.onTimeout`, so a real elapsed-time guard and one shared stop/recovery path are used instead. This platform limitation is not faked.

## Battery health APIs

- Cycle count is read only on API 34+ via `BatteryManager.EXTRA_CYCLE_COUNT`.
- Capacity level is read only on API 36+ via `EXTRA_CAPACITY_LEVEL`.
- Design capacity is treated as **not public** on all versions.
- OEM profile mapping covers Google, Samsung, Xiaomi/Redmi/POCO, Realme/OPPO/OnePlus, and unknown vendors. OEM-reported values are labelled; absent values stay unavailable.
- Negative sentinels are rejected; documented capacity levels 1–5 map; `-1`, `0`, and future values are unavailable.

## Storage

- SAF tree access works from API 26; system trash requires API 30+ where the provider supports it.
- All-files access behavior follows Android 11+ restrictions (`Android/data`, `Android/obb` excluded).
- RTL is supported; text uses start/end padding.

## Verification limits

- Tests run on an API 37 emulator (`sdk_gphone64_x86_64`).
- No API 26–36 matrix or non-Google OEM device was available.
- Manual TalkBack, positive system trash/restore dialogs, and a physical Android 13 device rerun remain pending.
