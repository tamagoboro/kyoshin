# 強震モニター（自分用 Android アプリ）

地震情報・緊急地震速報・津波予報（P2P地震情報 API）と、強震モニタ（防災科研）のリアルタイム震度を表示する自分用アプリです。

## インストール
[Releases](../../releases) から APK をダウンロードしてインストールします。`main` に push すると GitHub Actions がビルドします（`versionName` を上げると新しいリリースが作られます）。

## 主な機能
- 地震一覧・詳細（地図に震源と各地の震度）、震度フィルタ、過去の地震検索
- 緊急地震速報：全画面表示・警告音・P波/S波の円・自分の場所までのカウントダウンと推定震度（目安）
- 強震モニタ：リアルタイム震度の地図、近くの観測点のグラフ、揺れの検知通知、自動録画と再生
- 通知：震度・地域・夜間の条件、マナーモードでも鳴らす、読み上げ
- ウィジェット、常駐通知、横向きモニター画面
- 分析：月別回数、地域別、ヒートマップ、群発地震の検知
- 防災：チェックリスト、無事を送る、避難所・ハザードマップ
- 開発者向け：受信ログ、テストデータ、サンドボックス接続

## 注意
- 自分用です。緊急地震速報は端末標準の機能（エリアメール）もオンにしてください。
- 推定震度・到達時間は目安です。

## データ・クレジット
- 地震情報：[P2P地震情報](https://www.p2pquake.net/)（気象庁の情報）
- リアルタイム震度：[強震モニタ](http://www.kmoni.bosai.go.jp/)（防災科学技術研究所）
- 地図：地球地図日本（国土地理院）、[dataofjapan/land](https://github.com/dataofjapan/land) の変換データを簡略化
- 観測点の画像上の位置・走時表：[KyoshinEewViewer for ingen](https://github.com/ingen084/KyoshinEewViewerIngen)（MIT License）
- 色→震度の変換式：[KyoshinMonitorLib](https://github.com/ingen084/KyoshinMonitorLib)（MIT License）
