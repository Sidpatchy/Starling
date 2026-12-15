# Starling

Starling is a focused chat client for Reticulum, built with Kotlin Multiplatform
and Compose Multiplatform. Android, desktop, and iOS share the same UI.

**Not yet ready for production use.**

[![Join the iOS beta on TestFlight](assets/badges/testflight.svg)][testflight]
[![Add Starling’s iOS source via AltDirect](assets/badges/altdirect.svg)][altdirect]
[![Get Starling for Android with Obtainium](assets/badges/obtainium.svg)][obtainium]

[testflight]: https://testflight.apple.com/join/qf51WfDA
[altdirect]: https://altdirect.app/?url=https://raw.githubusercontent.com/Sidpatchy/Starling/altstore/source.json
[obtainium]: https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22:%22com.sidpatchy.Starling%22%2C%22url%22:%22https://github.com/Sidpatchy/Starling%22%2C%22author%22:%22Sidpatchy%22%2C%22name%22:%22Starling%22%2C%22additionalSettings%22:%22%7B%5C%22includePrereleases%5C%22:true%2C%5C%22fallbackToOlderReleases%5C%22:true%2C%5C%22apkFilterRegEx%5C%22:%5C%22-android%5B.%5Dapk%24%5C%22%7D%22%7D

## Screenshots

Starling’s desktop and mobile layouts in Local Preview.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="assets/screenshots/desktop-dark.png">
  <img src="assets/screenshots/desktop-light.png" alt="Desktop chat in #reticulum with the channel list on the left and room members on the right.">
</picture>

<p align="center">
  <img src="assets/screenshots/mobile-navigation.png" width="32%" alt="Mobile navigation drawer showing networks and channels.">
  <img src="assets/screenshots/mobile-channel.png" width="32%" alt="The #general channel in light mode with a compact, IRC-style transcript.">
  <img src="assets/screenshots/mobile-dm.png" width="32%" alt="Direct messages with juniper in dark mode with chat bubbles.">
</p>

## Philosophy
A decentralized communications network should not depend on the continued goodwill of any individual, including its original author.

Starling is built on the belief that the freedom to communicate must extend to the software through which we communicate. That includes the freedom to inspect, modify, redistribute, and independently maintain that software.

Source availability alone does not constitute [software freedom](https://web.archive.org/web/20261212191057/http://www.gnu.org/philosophy/free-sw.html).

We reject [licensing](https://github.com/ratspeak/rsLXST/blob/b4d3f9edf17879f0ccdc6fa1db2d5f871099e575/LICENSE#L3-L5) [models](https://github.com/markqvist/LXST/blob/6a329bf6d956ca8b15077d4c470afe4cb7c669cc/LICENSE#L151-L152) that reserve the right to determine who may participate in the development of an ecosystem, distribute modified implementations, or build upon existing work.

We reject restrictions on [commercial use](https://github.com/markqvist/Sideband/blob/709a5c89eafee7251325193d712fab8bd6b48001/LICENSE#L159-L164), [fields](https://github.com/markqvist/Reticulum/blob/88bbf939a8e2a3b61f2504d011cfd685c9de290c/LICENSE#L12-L18) [of](https://github.com/markqvist/LXMF/blob/15ca16fc37e7992cbc6c18cc936479befebad91c/LICENSE#L12-L18) [endeavor](https://github.com/ratspeak/Ratspeak/blob/4bc3012b9c886ec8e29f26914d4704f6182fa727/LICENSE#L12-L18), and the perpetuation of those restrictions across [alternative](https://github.com/ratspeak/rsReticulum/blob/11fec6e16e759dbc286339eb4133403d720ad6b5/LICENSE#L17-L23) [implementations](https://github.com/ratspeak/rsLXMF/blob/d5394aadbbd2f1540eebf88ec0634cfe210bc0dd/LICENSE#L17-L23).

Where existing implementations conflict with these principles, we will pursue independent alternatives. Where existing protocols present insurmountable barriers to those freedoms, we will develop and openly document alternatives.

These principles apply equally to Starling itself.

Above all else, **you should never need our permission to replace us.**