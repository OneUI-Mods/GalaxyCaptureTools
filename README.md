# Galaxy Capture Tools

[![GitHub stars](https://img.shields.io/github/stars/OneUI-Mods/GalaxyCaptureTools?style=flat-square&color=e0a500)](https://github.com/OneUI-Mods/GalaxyCaptureTools/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/OneUI-Mods/GalaxyCaptureTools/total?style=flat-square&color=007ec6)](https://github.com/OneUI-Mods/GalaxyCaptureTools/releases)
[![GitHub release](https://img.shields.io/github/v/release/OneUI-Mods/GalaxyCaptureTools?style=flat-square&color=2da44e)](https://github.com/OneUI-Mods/GalaxyCaptureTools/releases/latest)
![Android 15+](https://img.shields.io/badge/Android-15%2B-168454?style=flat-square&logo=android&logoColor=white)

[日本語](README.md) · [English](README.en.md) · [한국어](docs/README.ko.md) · [简体中文](docs/README.zh-CN.md) · [繁體中文](docs/README.zh-TW.md) · [Русский](docs/README.ru.md) · [Português (Brasil)](docs/README.pt-BR.md) · [Bahasa Indonesia](docs/README.id.md) · [Türkçe](docs/README.tr.md) · [Español](docs/README.es.md)

Galaxy Capture Tools は、Android 標準と Samsung の画面録画・スクリーンショット機能を拡張する実験的な Vector モジュールです。

Android 15（API 35）以降 · 64 ビット ARM（`arm64-v8a`）専用 · 最新の署名済みリリース APK は [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) または [GitHub Releases](https://github.com/OneUI-Mods/GalaxyCaptureTools/releases) から入手できます。

## 主な機能

### 録画範囲と回転

- 録画開始時の動画サイズを保ち、端末の回転に合わせて映像を 90 度回して黒帯を抑えます。
- 180 度の持ち替えを無視する設定は、黒帯補正とは独立して切り替えられます。
- Samsung の「録画するエリア」から専用の選択画面を開き、履歴・一覧・検索を使ってアプリやウィンドウを選べます。
- 選択したメインウィンドウだけに録画を固定できます。

### 音声

- アプリ録画時は、対象アプリだけの音声と端末全体の音声を選べます。
- Android 標準と Samsung のどちらの録画でも、内部音声に通話の再生音を含められます。初期値はオフです。
- メディアとマイクを同時に録音したり、スピーカー使用時にマイクを優先したりできます。Samsung の録画では録音音量も調整できます。

### 操作画面とスクリーンショット

- 録画操作バー、カウントダウン、右側に重複表示されるミラーリングアイコンを個別に調整できます。
- Samsung の録画操作表示を右側に移しても、タップで録画を停止できます。縦画面向けの設定で、初期値はオフです。
- 録画中の回転や連続スクリーンショットで、操作画面の映り込みを抑えます。
- スクリーンショットと画面録画の制限解除を別々に設定できます。初期値はどちらもオフです。
- ゲーム中のスクリーンショットツールバーを非表示にしたり、撮影直後の自動解析を省略したりできます。
- **保存後のスクショ解析を CPU 10% に制限**できます（root 権限が必要）。Samsung の保存後解析プロセスを全コア合計 CPU 時間の 10% に抑え、定常的なサブシェル生成を避けた省電力バックオフ監視で負荷を軽減します。
- Samsung キャプチャや SystemUI のスクリーンショット処理をメモリ上で待機させ、撮影時の起動処理を減らせます。待機中は RAM の使用量が増えます。
- Samsung キャプチャを待機させたまま、不要な GPU・描画キャッシュを自動解放できます。この設定をオンにすると、ツールバーが閉じて少し経ってから、DexKit で特定した解放処理が実行されます。
- Samsung キャプチャの「カスタム設定」と本アプリの設定は連動します。

v0.4.15 以降、撮影画面のガラス表示は [Galaxy Glass Tools](https://github.com/OneUI-Mods/GalaxyGlassTools) で設定します。旧版の設定は Galaxy Glass Tools が一度だけ引き継ぎます。

## 対応環境

インストールには Android 15（minSdk 35）以降の 64 ビット ARM（`arm64-v8a`）端末が必要です。ターゲットは Android 17（targetSdk 37）です。モジュールの利用には、対応する root 環境と libxposed API 102 対応の Vector が必要です。

- **Android 15・16 の Galaxy** では、対応する Samsung キャプチャでゲーム中のツールバー非表示と撮影直後の自動解析の省略を利用できます。Android 16 では、必要な内部構造が一致すれば画面録画機能も利用できます。
- **Android 17 / One UI 9 以降の Galaxy** では、機種名やビルド番号で一律に制限せず、SystemUI、Samsung キャプチャ、システム側の内部構造を機能ごとに照合して適用します。確認状況は [Android 17 の互換性記録](docs/compatibility/android17.md) を参照してください。

## 導入・使い方

1. [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) または [GitHub Releases](https://github.com/OneUI-Mods/GalaxyCaptureTools/releases) から署名済みのリリース APK をインストールします。同じパッケージの更新は上書きできます。
2. Vector でモジュールを有効にし、Android システム、SystemUI、Samsung キャプチャを対象に選択します。Android 15・16 でスクリーンショット機能だけを使う場合は Samsung キャプチャを選択します。
3. システム側に初めてモジュールを読み込むときは、ソフトリブートを行います。
4. 本アプリで全体スイッチをオンにし、使いたい機能を選びます。設定は次の録画・撮影から反映されます。重要な録画の前には短い録画で映像と音声を確認してください。

Samsung の設定アプリでは「便利な機能 → 画面キャプチャと画面録画 → カスタム設定」からも設定を開けます。

### タブと表示設定

- **共通** では、Android 標準と Galaxy の両方に適用する設定を変更できます。
- **Galaxy** では、Samsung キャプチャ専用の機能を設定できます。
- **状態** では、対象ごとの読み込み状況を確認し、クラッシュ保護を解除できます。
- **情報** では、バージョンの確認、自動起動と Material You の切り替え、ライセンスの閲覧ができます。

スクリーンショット専用モードでは「共通」タブと自動起動スイッチは表示されません。

アプリ全体で Material 3 のライトテーマとダークテーマに対応しています。対応端末で「情報 → Material You」をオンにすると、壁紙の色に合わせたダイナミックカラーを適用します。オフの場合や非対応端末では標準のブルーテーマを使います。

「情報 → オープンソースライセンス」からライセンスを全画面で閲覧できます。「このアプリ」には本アプリの MIT ライセンスを、「オープンソースライブラリ」には依存ライブラリのライセンスを表示します。一覧の検索とライセンス本文のコピーに対応しています。

## 対応言語

アプリは以下の全 10 言語に対応しています。Android 13 以降の OS 標準「アプリの言語」設定（設定 → アプリ → Galaxy Capture Tools → 言語）から、端末の言語とは別にアプリ単体の表示言語を切り替えられます。

- 英語（`en`）
- 日本語（`ja`）
- 韓国語（`ko`）
- 簡体字中国語（`zh-CN`）
- 繁体字中国語（`zh-TW`）
- ロシア語（`ru`）
- ポルトガル語（ブラジル）（`pt-BR`）
- インドネシア語（`id`）
- トルコ語（`tr`）
- スペイン語（`es`）

## 端末起動時の自動起動

「情報 → 端末起動時に自動起動」で切り替えます。未設定の場合はオンで、以前にオフにした設定は維持されます。自動起動は選択済みの機能だけを復帰し、全体スイッチ、権限、ロック中の制限は変更しません。オフでも、対象アプリを開いたときに設定を取得できます。

## 起動後の初回ロック解除

設定の準備と、設定や保存済みの解析結果を使うフックの初期化は、端末起動後の初回ロック解除まで待ちます。解除はシステムからの通知で検知し、定期監視や新たな常駐サービスは使いません。その後の再ロックで初期化を繰り返すことはなく、消灯時の省電力・セキュリティ動作も維持されます。

## 更新後の互換性確認

対象アプリの更新後は、Galaxy Capture Tools を一度開いて準備を完了してから、対象アプリを開き直してください。他の OneUI Mods アプリは不要です。

DexKit 2.3.1 で機能ごとの適用先を動的に特定します。探索結果は本アプリ内に対象アプリごとに保存し、変更がなければ再利用します。適用先を一意に特定できない機能は停止します。すべての OS・アプリ更新への対応を保証するものではありません。

## 安定性と軽量化

- DexKit による探索とクラッシュ保護（HostGuard / CrashGuard）を横断的に見直し、探索結果の世代管理、実行時キャッシュ、ネイティブライブラリの読み込み、設定プロバイダでの障害処理を強化しています。
- SystemUI のメインスレッドや音声・録画フォールバック処理、保存後スクショ解析の CPU 制限監視を最適化し、定常時の負荷や不要なリソース検索を抑えています。
- リリース APK に含めるネイティブライブラリは `arm64-v8a` 用のみです。R8 でコードとリソースを縮小し（`minifyEnabled`・`shrinkResources`）、`localeFilters` で翻訳を対応する 10 言語に絞っています。不要なメタデータも除外し、V2/V3 署名付きリリースとして APK サイズと対象プロセス内の DEX メモリ使用量を削減しています。

## 制限事項

### 録画範囲と映像

Samsung の「画面の一部」には回転補正を適用しません。回転以外で縦横比が変わると、内容を切り取らないように余白が残る場合があります。固定したウィンドウを離れると、他のアプリを映さず、黒画面または直前の映像になります。付属するメニューやポップアップは一緒に映る場合があります。

DRM などで保護された一部の映像は、制限解除をオンにしても黒くなる場合があります。

### 通話音声と録音範囲

「共通 → 音声・ステータスバー → 内部音声に通話音声を含める」と Samsung キャプチャの「カスタム設定 → 音声」にあるスイッチは連動します。オンにすると通話用に分類された再生音を内部音声に含め、オフにすると除外します。初期値はオフで、変更は次の録画から反映されます。対象アプリのみの指定とマイクの録音モードは維持されます。

通話音声の収録は実験段階です。携帯回線の通話、Bluetooth などの音声経路、アプリが独自に処理する通話音声は収録できない場合があります。メディア扱いの音声や、スピーカーからマイクに入る音は、このスイッチをオフにするだけでは除外できません。

対象アプリだけを録音する場合は、そのアプリの再生キャプチャ制限にも従います。録音音量の調整は端末の再生音量には影響しません。

## 停止とクラッシュ保護

全体スイッチをオフにすると、個別設定を保存したまますべての拡張を停止します。モジュールを完全に無効にするには、Vector で無効にして対象プロセスを再読み込みします。

異常終了が続くと、HostGuard が対象プロセスへのフックを停止します。原因を解消してから「状態 → クラッシュ保護を解除」を選び、ソフトリブートしてください。モジュールまたは対象アプリのバージョンが変わると、保護状態は自動でリセットされます。

## 開発者向け情報とライセンス

ビルド手順、内部構造、検証方法は [開発者向けガイド](docs/development.md) と [ビルド環境](docs/build-environment.md) を参照してください。不具合は端末名、OS と対象アプリのバージョン、再現手順を添えて [Issues](https://github.com/OneUI-Mods/GalaxyCaptureTools/issues) へお知らせください。

本アプリは [MIT ライセンス](LICENSE) で公開しています。依存ライブラリの表記はアプリ内または同梱の第三者ライセンスを参照してください。Samsung の公式アプリではありません。

[OneUI Mods のアプリ一覧](https://github.com/OneUI-Mods)

## 開発を応援する

このプロジェクトが役に立ったら、[GitHub Sponsors](https://github.com/sponsors/ryuya0124) で開発を応援していただけるとうれしいです。

[![開発を応援する](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
