# Vakrokti KDP Widget

An Android home-screen widget and companion app for Amazon KDP Reports, styled in the Vakrokti brand system. It displays Estimated royalties, Orders and KENP across Today, Yesterday and This month with a one-tap Refresh control and configurable background sync.

## Build the APK with GitHub Actions

1. Create a new **private** repository on GitHub.
2. Unzip `vakrokti-kdp-widget.zip` and upload all files (including the hidden `.github/workflows/build-apk.yml` folder) to the repository root, or push them with git:
   ```bash
   git init
   git add .
   git commit -m "Initial Vakrokti KDP Widget"
   git branch -M main
   git remote add origin https://github.com/<your-username>/<your-repo>.git
   git push -u origin main
   ```
3. Open the **Actions** tab in your GitHub repository. The **Build Vakrokti KDP Widget APK** workflow starts automatically (you can also trigger it manually with **Run workflow**).
4. Once the build finishes (about 2 minutes), scroll down to **Artifacts** and download `vakrokti-kdp-widget-apk`.
5. Unzip the downloaded artifact on your Android phone and tap `app-debug.apk` to install it (allow installing unknown apps from your browser or file manager if prompted).

## First-time setup on Android

1. Open **Vakrokti KDP** and tap **Sign in to KDP**.
2. Log in to your Amazon KDP account (including 2FA). Once the KDP Reports dashboard finishes loading, the app reads Today, Yesterday and This month automatically and returns to the main screen.
3. Choose your auto-refresh interval (default is **Every 2 hours**, or switch to **Manual only**).
4. Long-press your Android home screen, open **Widgets**, find **Vakrokti KDP** and place the 4x2 widget.

## Notes on KDP sessions and battery optimization

- **Privacy:** Your Amazon credentials and session cookies stay exclusively inside Android's local WebView cookie store on your device. No external servers are used.
- **Session expiry:** Amazon periodically expires KDP sessions. When that happens, the widget footer shows `Session expired. Tap to sign in`. Tap the widget to open the sign-in screen and refresh.
- **Background sync:** If your phone aggressively restricts background apps (common on Xiaomi, OnePlus and Samsung devices), set **Vakrokti KDP** to **Unrestricted** under App Info > Battery so scheduled refreshes run on time.
