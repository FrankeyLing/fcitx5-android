# Custom keyboard layout format

The virtual text keyboard stores its layout as a small versioned JSON document. The
current value is kept in the `custom_keyboard_layout` preference and is consumed by
`KeyboardLayoutCodec` when `TextKeyboard` is created.

```json
{
  "version": 1,
  "rows": [
    ["letter/Q/1", "letter/W/2"],
    ["caps", "backspace", "language", "space", "return"]
  ]
}
```

Tokens describe existing key actions. `letter/<letter>/<swipe punctuation>` creates
an alphabet key, `symbol/<character>` creates a symbol key, and the control tokens
are `caps`, `backspace`, `comma`, `language`, `space`, `return`, and
`layout-switch/?123`. The slash punctuation uses the token `slash` to avoid an
ambiguous separator. A layout may reorder or omit ordinary keys, but it must keep
`caps`, `backspace`, `language`, `space`, and `return`, because the runtime updates
those controls by view ID.

`KeyboardLayoutCodec.parseEditable` rejects invalid user input so the editor never overwrites the
last known-good preference. The editor is available under Settings → Virtual Keyboard → Custom
keyboard layout; it supports editing the versioned JSON document, Cancel, and Reset. Saving or
resetting persists to the existing `custom_keyboard_layout` key and immediately rebuilds the text
keyboard when it is active. If the numeric keyboard is active, the new layout is used the next time
the text keyboard is selected. Legacy or damaged stored values remain safe: normal decoding still
falls back to the built-in layout.

The keyboard and settings preview both use `KeyboardLayoutCodec.resolve` so they share the token
mapping.
