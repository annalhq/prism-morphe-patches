# Prism Patches

An independent [Morphe](https://morphe.software/) patch bundle for integrating [Prism](https://github.com/annalhq/prism) with NewX on Android.

## Current support

<!-- PATCHES_START -->

**Prism inline action (prototype)** is an opt-in patch for NewX `12.53.0-prod.01` on arm64. On posts where NewX shows an inline Grok button, the patch replaces it with **Save to Prism**. Tapping the prototype displays the post permalink in a development toast. Saving posts is planned for a later milestone.

<!-- PATCHES_END -->

When patching with Piko v3.13.0 and its NewX settings enabled, open **Piko Settings → Prism → Connection**. Generate a pairing code under **Account** in your Prism instance, then paste it into the connection screen. You can test or disconnect the saved connection from the same screen.

## Build locally

Use JDK 21, Android SDK Platform 37.0, and Android SDK Build Tools 36.0.0.

```sh
./gradlew :patches:buildAndroid
```

The patch bundle is generated at `patches/build/libs/patches-*.mpp`.

## License

[GNU General Public License v3.0](LICENSE)
