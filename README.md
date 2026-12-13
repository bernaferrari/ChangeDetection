<p align="center">
  <img src="store-listing/en-US/readme/banner.jpg" width="100%" alt="ChangeDetection">
</p>

<p align="center"><strong>Stop refreshing. See what changed.</strong></p>

<p align="center">Watch prices, restocks, deadlines or any page you keep checking.<br>Get an alert, open it, and see exactly what moved.</p>

<p align="center">
  <a href="https://play.google.com/store/apps/details?id=com.bernaferrari.changedetection"><img src="https://play.google.com/intl/en_us/badges/static/images/badges/en_badge_web_generic.png" height="80" alt="Get it on Google Play"></a>
  <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22com.bernaferrari.changedetection%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fbernaferrari%2FChangeDetection%22%2C%22author%22%3A%22bernaferrari%22%2C%22name%22%3A%22ChangeDetection%22%7D"><img src="assets/obtainium-badge.png" height="80" alt="Get it on Obtainium"></a>
</p>

## The alert is just the start

<p align="center">
  <img src="store-listing/en-US/readme/what-changed.jpg" width="100%" alt="See exactly what changed: a product page with its new price marked, and a fellowship deadline moved from 31 October to 14 November">
</p>

- **Compare the way you need.** Screenshots side by side, the text that changed, or the page source.
- **Focus on one part.** Watch the section that matters and leave out ads and timestamps.
- **Keep the history.** The first successful check saves a baseline. Later checks save a version when the page meets your change criteria. Choose a saved version to compare it with the one before it.

## When timing matters

<p align="center">
  <img src="store-listing/en-US/readme/tools.jpg" width="100%" alt="Built for the moment it changes: an alert in the notification shade, Quick Monitor checking every 30 seconds, and every saved version">
</p>

For a ticket release, a restock or a deadline, **Quick Monitor** checks the pages you pick every 5
to 60 seconds for up to three hours. It uses more battery and data, so choose the pace you need.

## On a bigger screen

<p align="center">
  <img src="store-listing/en-US/readme/big-screen.jpg" width="100%" alt="Every change, side by side: Home beside a price drop from $1,599 to $1,349 on a landscape tablet, and a deadline change on a phone in dark mode">
</p>

## Your device does the checking

Watched pages, settings and history stay on your device. There is no account, no hosted service and no analytics. Websites still see the requests your device makes to check them. [Privacy policy](PRIVACY.md).

Start with **Text**. If the preview includes what you want to watch, keep the direct check. It
fetches the page without running scripts or loading images, so it’s usually faster and uses less
data. If the text only appears after the page runs JavaScript, open it in the in-app browser and
choose **Use browser text**.

For a page that requires a sign-in, sign in inside Change Detection and save the watch using browser text or screenshots. Those checks can reuse the session while it lasts. Direct text and source checks fetch the address without browser cookies. A check that lands on a sign-in form stops and keeps your history. On Android, both the in-app browser and scheduled checks block third-party cookies. A sign-in that depends on cookies from another site may require a direct sign-in on the watched site, if it offers one.

On Android, Chrome and other external browsers keep separate sessions from Change Detection. A site that opens in Chrome can still block a background check. If the site offers an RSS feed or another URL intended for automated access, watch that instead.

On Android and iOS, page screenshots are captured with [KMPwright](https://github.com/bernaferrari/kmpwright).

## Where it runs

| Platform | Status |
| --- | --- |
| **Android 8+** | Available on [Google Play](https://play.google.com/store/apps/details?id=com.bernaferrari.changedetection), via [Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22com.bernaferrari.changedetection%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fbernaferrari%2FChangeDetection%22%2C%22author%22%3A%22bernaferrari%22%2C%22name%22%3A%22ChangeDetection%22%7D), or as an [APK from GitHub Releases](https://github.com/bernaferrari/ChangeDetection/releases). |
| **Desktop** | Development build. |
| **iOS** | Development build. |
| **Browser demo** | The interface with sample data; it does not watch live pages. |

Available on Android in English, Spanish, Italian, Portuguese, German, Hindi, Bengali, Simplified Chinese, French, Indonesian, Arabic and Russian.

<sub>Building from source? See [DEVELOPMENT.md](docs/DEVELOPMENT.md).</sub>
