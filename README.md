# 模擬店 注文管理（Android 端末アプリ）

Sunmi T2s 向けのネイティブアプリです。Square Terminal で受けた注文を kds（`kds.omnibits.jp`）経由で受け取り、
調理と受け渡しのステータスを管理します。見た目と操作は、以前の「模擬店 注文管理端末」（`jp.shoppos.register`）に合わせています。

```
Square Terminal（純正 POS で会計・レシート＝整理券）
   └─ Webhook ─▶ kds（pos.omnibits.jp/api/webhooks/square）
                   └─ WebSocket（role=kds, 端末トークン）─▶ このアプリ（T2s）
                                                            ├─ 注文状況（調理中／済み・取消）
                                                            ├─ 背面ディスプレイ：お客様向けの呼び出し番号
                                                            └─ 内蔵プリンタ：厨房伝票（任意）
```

## 画面

| 画面 | 内容 |
|---|---|
| 注文状況 | 「調理中」と「済み・取消」の 2 列。注文は入った時点で「調理中」に並び、カードの「できた」1 タップで「済み」になる（その場で渡す運用なので、調理開始・お渡し待ちの段はない）。カードを選ぶと上のツールバーで「戻す・取消・再印刷」。明細の行をタップすると調理済みの ✓ が付く。待ち時間は 5 分で黄、8 分で赤。 |
| 在庫 | 材料（パン・ウインナー）の残り。注文が入るとサーバ側で自動で減り（ホットドッグ 1 本 = パン 1・ウインナー 1）、取消で戻る。どれかが足りなくなると Square でホットドッグが自動で売り切れ、補充すると自動で販売再開。「＋1／＋10／−1／数を入力」で補充・数え直し。 |
| 売り切れ | Square の商品ごとに「売り切れにする／販売を再開する」。Square の在庫管理（在庫 0）で表すので、Terminal の純正 POS にも「売り切れ」が出る。トッピングは Square の仕様で対象外。 |
| メンテナンス | 接続設定（サーバー URL・店舗 slug・端末トークン・端末名）、プリンタ（状態更新・紙送り・テスト印刷）、動作の切り替え（新規注文で伝票印刷・通知音・背面ディスプレイ）。 |
| 背面ディスプレイ | 「お受け取りできます」（「できた」から 3 分間）を大きく、「ただいま準備中」を小さく表示。番号だけで、注文内容や金額は出さない。 |

呼び出し番号は Square のレシート番号（例 `Ab3K`）です。kds 側で、Terminal が印字する番号に合わせています。

## 接続の準備

1. kds の店舗設定 →「端末」で、種類「注文管理アプリ（Android 端末）」の端末トークンを発行する
2. アプリの「メンテナンス」で、店舗 slug（例 `ri-one-e15ed9`）とトークンを入力して「保存して接続」
3. ヘッダが「サーバ 接続中」（緑）になれば完了

トークンは端末の中にだけ保存されます（APK には入っていません）。端末を紛失したら、kds の設定画面でトークンを失効させてください。

## ビルドとインストール

JDK 21 と Android SDK（`local.properties` の `sdk.dir`）が必要です。JDK 26 では Gradle 8.11 が動きません。

```bash
cd ~/ws/kds/android
JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home ./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### デバッグ版だけの設定投入

動作確認用に、デバッグ版は起動時の引数で接続設定を受け取れます（リリース版では無視）。

```bash
adb shell am start -n jp.omnibits.kdsterminal/.MainActivity \
  --es server https://kds.omnibits.jp --es slug ri-one-e15ed9 --es token <端末トークン>
```

ローカルの kds（`npm run preview` / `wrangler dev`）で試すときは `adb reverse tcp:8787 tcp:8787` をして
`--es server http://127.0.0.1:8787` を渡します。平文 HTTP は `127.0.0.1` / `localhost` だけ許可しています。

## 構成

| ファイル | 役割 |
|---|---|
| `data/Models.kt` | kds の `Order` / `ServerEvent` / `ClientEvent` の Kotlin 版（`src/lib/types.ts` と対応） |
| `data/OrderHub.kt` | WebSocket 接続・再接続・ping、注文の状態、楽観更新、新着／できあがりのイベント |
| `data/Prefs.kt` | 接続設定と動作設定（SharedPreferences） |
| `device/KitchenPrinter.kt` | Sunmi 内蔵プリンタ（AIDL）で厨房伝票 |
| `device/Chime.kt` | 通知音（システムトーン） |
| `customer/CustomerDisplay.kt` | 背面ディスプレイ（`Presentation`）のお客様向け画面 |
| `ui/` | 注文状況・メンテナンス・配色と共通部品 |
