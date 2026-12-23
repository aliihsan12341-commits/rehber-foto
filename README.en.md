<p align="center"><img src="docs/icon.svg" width="112" alt="Rehber Foto icon"></p>
<h1 align="center">Rehber Foto</h1>
<p align="center">
  Adds WhatsApp profile photos to your Android contacts and shows the photo <b>large</b> during calls.<br>
  Free · open source · no ads · no server of its own · no root
</p>
<p align="center"><a href="README.md">Türkçe</a> · <b>English</b></p>
<p align="center"><a href="../../releases/latest"><b>⬇️ Download the APK</b></a></p>

<p align="center">
  <img src="docs/ekran/arama.png" width="30%" alt="Large photo during a call, with the phone's own buttons below">
</p>
<p align="center"><sub>The person, number and picture shown are examples.</sub></p>

> [!WARNING]
> **This is an unofficial project and is not affiliated with WhatsApp or Meta.** WhatsApp does not allow
> unofficial clients and may **restrict accounts that use them, temporarily or permanently**.
> If you do not accept that risk, do not connect WhatsApp: the photo during calls works without it.

> [!NOTE]
> "Rehber Foto" is Turkish for "contact photo". The app itself is in Turkish for now, so the Turkish button names are given in brackets below.

## Features

- **Profile photos:** Fetches the WhatsApp photos of the people in your contacts. You see the old and the new photo side by side and choose which ones to save.
- **Large photo during calls:** When somebody who has a photo in your contacts calls you, or you call them, their photo and name appear in the upper part of the screen. **Your phone's own call buttons stay free below**, and you do not have to replace your phone app. Buttons and quick messages keep their own colours, like a card in front of the photo. When you open the keypad or the messages, the photo shrinks to a strip at the top; touch the strip to enlarge it again. The photo stays until the call ends, can be closed with ✕, and its height can be adjusted.
- **Monthly update (optional):** Renews changed WhatsApp photos once a month and leaves photos you set yourself alone.
- **Cleaner picture:** Photos are enlarged on the phone with a high-quality method. No AI is used and faces are not altered.

## Installation

**You need:** Android 8.0 or later. Android 10 or later for the photo during calls.

1. Download the APK file of the [latest version](../../releases/latest) to your phone and open it.
2. If Android asks, allow installing from this source. A warning is normal because the app is not on the Play Store.
3. Back up your contacts before first use (for example Google Contacts > Export).

## Usage

### Photo during calls
1. Turn on **Show the photo during calls** (*Aramalarda fotoğrafı göster*).
2. Grant the permissions one after the other. If Android says "restricted setting": *Settings > Apps > Rehber Foto > ⋮ > Allow restricted settings*.
3. Try it with **See an example** (*Örneğini gör*). If the photo covers the call buttons, reduce its height.

While you are using the phone, most phones show incoming calls in a small window. The photo is not shown for these calls so that Answer and Decline stay visible. If your phone opens them in full screen, you can enable the photo for them in the settings.

The app uses Android's "caller ID & spam" role. If you use an app such as Truecaller for this, Rehber Foto takes its place. It never blocks a call by itself.

### WhatsApp photos
1. Enter your number and tap **Request linking code** (*Bağlama kodu iste*). Numbers outside Turkey need the country code, for example +49.
2. Enter the code in WhatsApp under *Linked devices > Link a device > Link with phone number instead*.
3. Tap **Fetch photos** (*Fotoğrafları getir*), review the list and confirm.

You can disconnect at any time, in the app or in WhatsApp's *Linked devices* list. The photos stay in your contacts.

## Privacy

- The app has **no server of its own**. Nothing is sent to the developer; there are no ads, no tracking and no analytics.
- The internet is used only to connect to **WhatsApp's servers**. The numbers in your contacts are sent there to find out whether they use WhatsApp.
- As a linked device, the app technically also receives new messages. It does not show, store or forward them. Your chat history is not downloaded.
- The login data stays on the phone in the app's private storage and is not included in backups.
- Large versions of the photos are kept in the app's private storage for the call screen and are deleted when you uninstall the app.
- Photos are written to your contacts. If a contact belongs to a Google account, the photo is **synced to Google as well**.
- The number that calls you or that you call is used only on the phone, to find the person in your contacts.

The photos belong to the people they show. Use them only for your own contacts and for personal purposes.

| Permission | Why it is needed |
|---|---|
| Contacts (read, write) | To read numbers, save photos and find the caller |
| Internet | WhatsApp connection |
| Notifications, foreground service | To show the linking code and keep the connection open |
| Phone state | To notice when a call starts and ends |
| Display over other apps | To show the photo above the call screen |
| Run at startup | To continue the monthly update after a restart |

## Known limits

- WhatsApp photos usually have at most 640×640 pixels; more detail is not available.
- If the monthly update is off, tap **Fetch photos** to get new photos.
- Android does not allow a photo to be placed behind the phone's buttons. The area of the buttons is therefore left open: the photo is visible above and at the sides, not between the buttons.
- Android does not tell the app which button you touched. Touching an empty spot can therefore shrink the photo too, and it does not grow back by itself when you close the keypad; touch the strip.
- While the photo is shown, the phone's "calling" text and the call duration are hidden below it. They appear when you close the photo with ✕.
- Tested on only a few phones. Some brands, such as Xiaomi, may ask for extra permissions to show things on the lock screen or to run in the background.
- A change made by WhatsApp may break fetching photos.
- There is no iPhone version.

When you report a problem under [Issues](../../issues), include your phone model and Android version. **Do not share phone numbers, linking codes or screenshots that show your contacts.**

## Building from source

You need JDK 17, Android SDK 36, NDK 28.2.13676358, Go 1.27+ and [gomobile](https://pkg.go.dev/golang.org/x/mobile/cmd/gomobile).

```bash
export ANDROID_HOME=/path/to/android/sdk
export ANDROID_NDK_HOME=$ANDROID_HOME/ndk/28.2.13676358
./scripts/build-bridge.sh                # app/libs/bridge.aar
./gradlew :app:testDebugUnitTest         # tests
./gradlew :app:assembleDebug             # app/build/outputs/apk/debug
```

On Windows, put the project in a simple path such as `C:\apk-build` if your user folder contains spaces or non-English letters; the Android tools may fail otherwise.

| Place | Content |
|---|---|
| `bridge/` | WhatsApp connection (Go, whatsmeow) |
| `app/.../SyncEngine.kt`, `ContactRepository.kt` | Fetching photos, writing to contacts |
| `app/.../CallPhotoService.kt`, `CallOverlay.kt`, `CallViews.kt`, `PhotoContinuation.kt` | Photo during calls |
| `app/.../PhotoEnhancer.kt` | Enlarging and sharpening |

## Credits and licence

This project is based on [PicSync](https://github.com/sebastomat/picsync) by sebastomat. Added here: Turkish translation, photo during calls, monthly update, picture enhancement and support for 32-bit phones. The WhatsApp connection is provided by [whatsmeow](https://github.com/tulir/whatsmeow).

Rehber Foto is licensed under **[GPL-3.0](LICENSE)**: you may use, study, change and share it free of charge; if you distribute a changed version, you must publish its source under the same licence. The [MIT licence](LICENSES/PicSync-MIT.txt) of the code taken from PicSync remains in force. Other components: [third-party licences](app/src/main/assets/UCUNCU-TARAF-LISANSLARI.txt).

The software is provided as is, **without any warranty**. You are responsible for the consequences of using it, including account restrictions and loss of data. "WhatsApp" is a trademark of its owner and is mentioned for identification only.
