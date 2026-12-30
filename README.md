# Prism Patches

An independent [Morphe](https://morphe.software/) patch bundle for integrating [Prism](https://github.com/annalhq/prism) with NewX on Android.

## Current support

<!-- PATCHES_START -->

Experimental support for NewX `12.53.0-prod.01` on arm64 (Android 12L or later).

<!-- PATCHES_END -->

## Install with Morphe Manager

1. Add [Piko](https://morphe.software/add-source?github=crimera/piko) and import the locally built Prism `.mpp` as a separate patch source. After the first release, you can [add Prism from GitHub](https://morphe.software/add-source?github=annalhq/prism-morphe-patches) instead.
2. Select the original NewX `12.53.0-prod.01` arm64 XAPK. In Expert mode, enable **Prism inline action** alongside Piko’s NewX settings. Apply both sources in one pass.
3. Install the patched app. Open **Piko Settings → Prism → Connection**, choose a device name and paste a pairing code from **Account** in Prism. Tap **Connect**.

The connection screen also lets you rename the device, test the connection or disconnect. The settings screens require a compatible Piko settings host. See [compatibility](COMPATIBILITY.md) for the combinations checked with Piko 3.13.0.

## Save a post

Tap **Save to Prism** to save in the background. Press and hold to replace the suggested title, optionally **Add tag**, then tap **Save** or use the keyboard’s **Done** action. A filled icon marks posts confirmed by Prism during this session.

Set **Piko Settings → Prism → Title template** to customize quick saves. Tap `{username}` or `{display_name}` to insert a field. For example, `twt by {username}` becomes `twt by @example`.

## Placement

Choose **Inline action placement** in Morphe Manager when patching.

| Mode | Behavior |
| --- | --- |
| Replace Grok (default) | Uses the inline Grok slot where available. |
| Add dedicated Prism action (experimental) | Keeps Grok and adds Prism on supported main post rows with room for a 48 dp target. |
| Disabled | Leaves the post row unchanged. |

Under **Piko Settings → Prism**, toggle **Replace Grok** or **Show Prism button** and restart NewX to turn the installed mode off or on. Changing modes requires repatching.

**Show in share menu** is a separate Morphe option, off by default. It works with any inline mode. Leave at least one placement enabled to use Prism.

## Build locally

Use JDK 21, Android SDK Platform 37.0, and Android SDK Build Tools 36.0.0.

```sh
./gradlew :patches:buildAndroid
```

The patch bundle is generated at `patches/build/libs/patches-*.mpp`.

## License

[GNU General Public License v3.0](LICENSE)
