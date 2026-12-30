# Prism Patches

An independent [Morphe](https://morphe.software/) patch bundle for integrating [Prism](https://github.com/annalhq/prism) with NewX on Android.

## Current support

<!-- PATCHES_START -->

**Prism inline action** is an opt-in patch for NewX `12.53.0-prod.01` on arm64. Its default placement replaces the inline Grok button with **Save to Prism** wherever NewX shows that slot. Once paired, tap it and keep scrolling. Prism sends the save in the background and NewX shows a confirmation when Prism accepts it.

<!-- PATCHES_END -->

In Morphe Manager’s Expert mode, open **Inline action placement**. **Replace Grok** is the default. **Add dedicated Prism action (experimental)** keeps Grok and adds Prism on main post rows that use NewX’s packed layout and have room for the button. **Disabled** hides the inline Prism action. The choice takes effect when you patch NewX.

Enable **Show in share menu** to add **Save to Prism** to the post’s share sheet. It is off by default and can be used with any inline placement, including **Disabled**.

When patching with Piko v3.13.0 and its NewX settings enabled, open **Piko Settings → Prism → Connection**. Generate a pairing code under **Account** in your Prism instance, then paste it into the connection screen. You can test or disconnect the saved connection from the same screen.

Use **Piko Settings → Prism → Title template** to set the title for single-tap saves. For example, `twt by {username}` becomes `twt by @example`. Use `{display_name}` for the author’s profile name.

Press and hold **Save to Prism** to edit the title for one save. **Add tag** opens the list of existing Prism tags when you need it.

After Prism confirms a save, the icon fills for that post in the current app session and uses NewX’s active tint. A small Prism pill appears while NewX is in the foreground.

Prism uses the native inline Grok slot, so the button is available where NewX renders that slot. See the [Piko compatibility matrix](COMPATIBILITY.md) for tested patch combinations.

## Build locally

Use JDK 21, Android SDK Platform 37.0, and Android SDK Build Tools 36.0.0.

```sh
./gradlew :patches:buildAndroid
```

The patch bundle is generated at `patches/build/libs/patches-*.mpp`.

## License

[GNU General Public License v3.0](LICENSE)
