# Domain Glossary

## Session
A single launch-to-exit execution of a Flash title requested by the host launcher, bound to a session identifier and optional input configuration. **Session** owns the active input mode, custom keymap, and host-event correlation; stale commands carrying a different identifier are ignored.
_Avoid_: instance, launch, run.

## Input Mode
The active translation rule set that determines how gamepad controls reach the game: **Mouse Mode** (default at launch, where D-pad/stick moves the cursor and A/B click) or **Keys Mode** (where controls follow the configured keymap and passthrough rules).
_Avoid_: state, toggle, cursor mode.

## Keymap Triplet
A three-part binding `(player, sourceKey, targetKey)` mapping one player's physical gamepad key to a virtual keyboard key played inside the Flash content. Applied whenever no higher-priority control or mouse rule intercepts the event.
_Avoid_: mapping entry, rule tuple, remap item.

## Player Slot
A 1-based controller assignment (`1P`–`4P`) allocated to a connected gamepad for the lifetime of a session. Disconnecting a controller frees its slot without shifting remaining players; reconnecting fills the lowest open slot, and unmatched devices fall back to `1P`.
_Avoid_: port, device index, controller ID.

## Control Key
A reserved hardware button handled by the runtime itself regardless of the active game: Menu/Guide opens the host pause overlay, Select toggles **Input Mode**, and system navigation keys (Back, Home, App Switch) are swallowed so gameplay cannot accidentally exit to Android.
_Avoid_: system key, hotkey, intercept key.

## Passthrough Whitelist
The fixed set of navigation keys (directional pad, Enter, Space) allowed to reach the Flash player unmapped when no **Keymap Triplet** matches; all other unmapped keys are swallowed.
_Avoid_: fallback keys, default keys.

## Cursor
The on-screen pointer overlay drawn in the host's theme accent color and hidden automatically when **Input Mode** switches to Keys Mode.
_Avoid_: pointer, arrow, mouse view.

## Host Command
An inbound control message sent by the host launcher to a running **Session** to flip **Input Mode**, replace or clear the active keymap, or cleanly terminate playback.
_Avoid_: broadcast action, remote command.

## Runtime Event
An outbound notification sent from the runtime to the host launcher reporting gameplay-relevant state changes such as **Input Mode** switches and **Player Slot** hot-plug changes.
_Avoid_: HUD toast, status broadcast.
