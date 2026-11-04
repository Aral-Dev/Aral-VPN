# ARAL VPN 🚀
### A Modern Android VPN Client Powered by Xray Core

<p align="center">
  <strong>A modern, lightweight and feature-rich Android VPN client with a dedicated ARAL Panel integration.</strong>
</p>

<p align="center">
  <img src="app/src/main/res/drawable-nodpi/aral_logo.png" width="150" alt="ARAL VPN Logo"/>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Platform-Android-3DDC84?style=for-the-badge&logo=android&logoColor=white"/>
  <img src="https://img.shields.io/badge/Language-Kotlin-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white"/>
  <img src="https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4?style=for-the-badge&logo=jetpackcompose&logoColor=white"/>
  <img src="https://img.shields.io/badge/Core-Xray-111111?style=for-the-badge"/>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Version-2.0.1-blue"/>
  <img src="https://img.shields.io/badge/Min%20SDK-26-orange"/>
  <img src="https://img.shields.io/badge/Target%20SDK-34-green"/>
  <img src="https://img.shields.io/badge/Status-Active-success"/>
</p>

---

## ✨ Overview

**ARAL VPN** is a modern Android VPN client built with Kotlin, Jetpack Compose and the Xray core.

Designed with a clean interface, powerful server management tools and seamless integration with the ARAL management panel, it provides a unified environment for managing VPN connections, importing configurations and monitoring network performance.

ARAL VPN combines a dedicated panel integration with support for personal subscription links and manual server configurations.

### 🎯 Key Highlights

- Modern Android interface built with Jetpack Compose.
- Xray-powered VPN engine.
- Dedicated ARAL Panel integration.
- Multiple configuration and subscription management.
- Real connection latency testing.
- Live upload and download statistics.
- QR code and file-based configuration importing.
- Advanced connection settings.
- Automatic VPN connection after device reboot.

---

## 🚀 Features

### 🏠 1. Home Dashboard

A centralized dashboard for controlling and monitoring your VPN connection.

- Connect and disconnect with one tap.
- Real-time connection status.
- Live download speed monitoring.
- Live upload speed monitoring.
- Current server latency.
- Quick server selection.
- Connection status notification.

### 🌐 2. Server Management

Manage all your available VPN configurations in one place.

- Synchronize configurations from the ARAL panel.
- View available servers.
- Select your preferred server.
- Test individual server latency.
- Test all servers simultaneously.
- Organize panel, subscription and manual configurations.
- Delete user-imported configurations.

### 🔄 3. Subscription Management

Import and manage multiple VPN subscriptions.

Supported functionality:

- Add multiple subscription URLs.
- Synchronize subscriptions manually.
- Track the last synchronization time.
- Import individual configuration links.
- Import configurations through QR codes.
- Import configurations from text files.
- Decode Base64-encoded subscription responses.

### 🔐 4. ARAL Panel Integration

Connect the application directly to your ARAL management panel.

**Integration workflow:**

1. Enter your panel URL.
2. Enter your application token.
3. Save your settings.
4. Synchronize configurations from the panel.
5. Access the available servers in the application.

**API Endpoint:**

`GET /api/app/configs?token=APP_TOKEN`

Panel-provided configurations are displayed using their assigned names, such as `Aral 1`, `Aral 2`, etc. The original share link is not retained in the panel profile's raw-link display field.

### ⚙️ 5. Advanced Settings

Customize your connection behavior.

| Setting | Description |
|---|---|
| Panel URL | Configure your ARAL panel address |
| App Token | Authenticate with the panel API |
| SOCKS Port | Configure the local SOCKS port |
| Test URL | Customize the connection test endpoint |
| Remote DNS | Configure remote DNS |
| Auto Connect | Automatically reconnect after device boot |
| Bypass LAN | Bypass local network traffic |
| Log Viewer | Inspect core runtime logs |

### 📊 6. Network Diagnostics

Monitor connectivity and test network latency through the selected VPN profile.

Built-in test destinations:

- Google
- Cloudflare
- YouTube
- Gemini
- Apple
- Samsung

The application measures HTTP response latency through the selected proxy profile.

### 🔔 7. Background VPN Service

ARAL VPN uses Android's `VpnService` to maintain VPN connectivity.

- Foreground VPN service.
- Persistent connection notification.
- Live upload and download statistics.
- Connection duration tracking.
- Quick disconnect action from notification.
- Optional automatic connection after device reboot.

---

## 🔌 Supported Protocols

ARAL VPN recognizes the following configuration formats:

| Protocol | Import / Parsing | Connection |
|---|---|---|
| VLESS | ✅ | ✅ |
| VMess | ✅ | ✅ |
| Trojan | ✅ | ✅ |
| Shadowsocks | ✅ | ✅ |
| SOCKS | ✅ | ✅ |
| HTTP | ✅ | ✅ |
| Hysteria2 | ✅ | Not currently supported |
| TUIC | ✅ | Not currently supported |
| Juicity | ✅ | Not currently supported |

**Note:** Protocol parsing does not necessarily mean that the bundled Xray engine can establish a connection using that protocol. Hysteria2, TUIC and Juicity are currently recognized during import but are not supported by the connection implementation.

---

## 🛠️ Technology Stack

| Technology | Purpose |
|---|---|
| Kotlin | Main programming language |
| Jetpack Compose | Modern declarative UI |
| Material 3 | UI components |
| Xray Core | Proxy and VPN engine |
| Android VpnService | VPN tunnel management |
| Kotlin Coroutines | Asynchronous operations |
| StateFlow | Reactive state management |
| DataStore | Persistent application settings |
| OkHttp | Panel and subscription networking |
| ZXing | QR code scanning |
| Gradle | Build system |

---

## 🏗️ Project Architecture

```text
ARAL-VPN/
│
├── app/
│   ├── libs/
│   │   └── libv2ray.aar
│   │
│   └── src/main/
│       │
│       ├── assets/
│       │   ├── geoip.dat
│       │   └── geosite.dat
│       │
│       ├── java/com/aral/vpn/
│       │   │
│       │   ├── AralApp.kt
│       │   ├── MainActivity.kt
│       │   │
│       │   ├── core/
│       │   │   ├── AralConfigManager.kt
│       │   │   ├── AralCoreManager.kt
│       │   │   ├── ConfigParser.kt
│       │   │   ├── Format.kt
│       │   │   ├── PanelSyncManager.kt
│       │   │   ├── ProfileRepository.kt
│       │   │   ├── SettingsStore.kt
│       │   │   └── SubscriptionManager.kt
│       │   │
│       │   ├── service/
│       │   │   ├── AralVpnService.kt
│       │   │   └── BootReceiver.kt
│       │   │
│       │   ├── ui/
│       │   │   ├── AralRoot.kt
│       │   │   ├── components/
│       │   │   ├── screens/
│       │   │   └── theme/
│       │   │
│       │   └── viewmodel/
│       │       └── AralViewModel.kt
│       │
│       └── res/
│
├── gradle/
│   └── wrapper/
│
├── build.gradle.kts
├── settings.gradle.kts
├── gradle.properties
└── README.md
```

### Architecture Responsibilities

- **core:** Configuration parsing, Xray management, panel synchronization, subscriptions and persistent settings.
- **service:** VPN lifecycle, background execution and boot receiver.
- **ui:** Application screens, components and visual theme.
- **viewmodel:** Application state, connection management and UI communication.

---

## 📱 Requirements

| Requirement | Version |
|---|---|
| Android Studio | Recent stable version |
| JDK | 17 |
| Android SDK | API 34 |
| Minimum Android | Android 8.0 (API 26) |
| Gradle | 8.6 |
| Android Gradle Plugin | 8.4.2 |
| Kotlin | 1.9.24 |

### Supported Architectures

- ARM64-v8a
- x86_64

---

## 🔨 Build From Source

### 1. Clone the Repository

```bash
git clone https://github.com/YOUR_USERNAME/ARAL-VPN.git

cd ARAL-VPN
```

### 2. Configure the Xray Dependency

Place the required Xray binding library in:

```text
app/libs/libv2ray.aar
```

The current project uses a locally bundled AAR dependency.

Make sure the required library is available before building.

### 3. Open in Android Studio

Open the project directory and allow Gradle synchronization to complete.

Make sure JDK 17 and Android SDK 34 are installed.

### 4. Build the Application

```bash
gradle :app:assembleDebug
```

Or use Android Studio:

`Build → Build Bundle(s) / APK(s) → Build APK(s)`

The generated debug APK will be available under:

```text
app/build/outputs/apk/debug/
```

### 5. Release Build

Configure your own signing keystore locally before generating a signed release APK.

**Never commit private signing keys, passwords or keystore configuration files to the repository.**

---

## 🔗 Connect to ARAL Panel

To use the panel integration:

1. Open the application.
2. Navigate to Settings.
3. Enter your panel URL.
4. Enter your App Token.
5. Save the settings.
6. Open Subscriptions.
7. Select Synchronize from Panel.
8. Your available configurations will appear in the application.

---

## 🔒 Security Notes

- Never publish private signing keys or passwords.
- Never expose production App Tokens.
- Use HTTPS for panel communication.
- Keep private subscription URLs and server credentials out of screenshots and public issue reports.
- Review third-party dependency licenses before redistributing bundled binaries.

---

## 🗺️ Roadmap

Potential future improvements:

- [ ] Additional proxy protocol support.
- [ ] Enhanced connection diagnostics.
- [ ] More advanced traffic statistics.
- [ ] Improved subscription management.
- [ ] Connection profiles and customization.
- [ ] Additional interface themes.
- [ ] Performance and battery optimizations.

---

## 🤝 Contributing

Contributions, bug reports and feature suggestions are welcome.

If you discover an issue or have an idea for improving ARAL VPN, feel free to open a GitHub Issue or submit a Pull Request.

---

## 📄 License

A license has not yet been specified.

Please contact the project owner before redistributing or using this project commercially. A license should be added before declaring the repository open source.

---

<p align="center">
  <strong>ARAL VPN</strong>
  <br/>
  Built with Kotlin, Jetpack Compose and Xray Core.
  <br/>
  <sub>Secure connectivity. Simple management. Modern experience.</sub>
</p>
