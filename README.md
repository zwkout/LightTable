<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/images/logo-dark.svg">
  <img src="docs/images/logo-light.svg" width="400" alt="LightTable">
</picture>

カメラで撮った写真を、見やすく並べて表示する Android 用ギャラリーアプリ

![Android 13 以上](https://img.shields.io/badge/Android-13%2B-5F5F5B?style=for-the-badge&logo=android&logoColor=white) [![Apache License 2.0](https://img.shields.io/badge/License-Apache_2.0-5F5F5B?style=for-the-badge&labelColor=5F5F5B)](LICENSE)

<b>日本語</b> ・ <a href="README.en.md">English</a>

<a href="https://github.com/zwkout/LightTable/releases/latest"><img src="docs/images/download.svg" width="260" alt="APK をダウンロード"></a>

<br>

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/images/hero-dark.webp">
  <img src="docs/images/hero-light.webp" width="100%" alt="並んだ写真と、LightTable のライブラリとギャラリーの画面">
</picture>

</div>

## <img src="docs/images/mark.svg" width="18" alt=""> 写真を見る

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/images/feature-grid-dark.webp">
  <img src="docs/images/feature-grid-light.webp" width="44%" align="right" alt="撮影日ごとに並ぶ写真の一覧">
</picture>

**フォルダをアルバムとして表示**<br>
`DCIM/` や `Pictures/` の下のフォルダを、アルバムとして登録します。

**グリッドとギャラリー**<br>
撮影日ごとに区切ったグリッドと、写真集のように並べたギャラリーを切り替えて見られます。

**アルバム・タグ・カメラ・地図**<br>
4 つのタブから写真を探せます。カメラのタブでは写真が機種ごとにまとまり、地図のタブでは位置情報のある写真が地図の上に並びます。

**RAW と JPG を 1 枚で表示**<br>
RAW と JPG を同時に記録した写真は、2 つのファイルを 1 枚にまとめて表示します。

<br clear="all">

## <img src="docs/images/mark.svg" width="18" alt=""> SD カードから取り込む

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/images/feature-import-dark.webp">
  <img src="docs/images/feature-import-light.webp" width="44%" align="right" alt="SD カードの写真を選ぶインポートの画面">
</picture>

1. USB のカードリーダーで SD カードをつなぐと、ライブラリの上部に SD カードの欄が表示されます。
2. 「インポート」を押して、写真を選びます。取り込み済みの写真には緑のチェックが付きます。
3. 取り込み先のアルバムを選んで、「インポート」を押します。

取り込み先はカメラの機種ごとに記憶します。同じカメラで撮った写真なら、次からは前回のアルバムが選ばれた状態で始まります。

RAW と JPG を同時に記録した写真は、両方のファイルを取り込みます。設定で、JPG だけ、または RAW だけを取り込むようにもできます。

「接続したら通知」をオンにすると、次からは SD カードをつないだときに通知が届き、そこからインポートを開けます。

<br clear="all">

## <img src="docs/images/mark.svg" width="18" alt=""> そのほかの機能

<table>
<tr><td nowrap><b>タグ</b></td><td>旅行やテーマごとに写真を分類できます。タグはアプリの中だけで使うので、端末のフォルダには影響しません。</td></tr>
<tr><td nowrap><b>位置情報の付与</b></td><td>GPS のないカメラで撮った写真に、位置情報を付与できます。撮影場所は、Google マップのタイムラインを書き出したファイルと撮影時刻から割り出します。</td></tr>
<tr><td nowrap><b>編集</b></td><td>トリミング、角度の調整、90° の回転といった、最低限の編集ができます。</td></tr>
<tr><td nowrap><b>ウィジェット</b></td><td>指定したアルバム・タグ・カメラの写真を、ホーム画面にシャッフルで表示します。タップすると次の写真に替わります。</td></tr>
</table>

## <img src="docs/images/mark.svg" width="18" alt=""> インストール

[Releases](https://github.com/zwkout/LightTable/releases/latest) から APK をダウンロードして、インストールしてください。SD カードから取り込むには、端末の USB ポートにつなげるカードリーダーが必要です。

<details>
<summary><b>対応するファイル</b></summary>
<br>

- 画像：JPEG、HEIF、RAW（DNG、NEF、CR2、ARW、ORF、RW2、RAF など）。CR3 は非対応です。
- 動画：MP4、MOV など。一覧での表示と取り込みに対応しています。再生には端末の動画プレーヤーを使います。

</details>

<details>
<summary><b>ソースからのビルド</b></summary>
<br>

Android Studio で開くか、次のコマンドでビルドします。

```sh
./gradlew assembleDebug
```

地図を表示するには、Google Maps SDK for Android の API キーを `local.properties` に書きます。キーがなくてもビルドできますが、地図は表示されず、写真の位置を示す印だけが表示されます。

```properties
MAPS_API_KEY=あなたの API キー
```

</details>

## <img src="docs/images/mark.svg" width="18" alt=""> ライセンス

[Apache License 2.0](LICENSE)

アプリに同梱している書体（Noto Sans JP、Shippori Mincho、JetBrains Mono）は SIL Open Font License 1.1 です。
