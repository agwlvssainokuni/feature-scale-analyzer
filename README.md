# Feature Scale Analyzer（fsa）

ソースコードを読み、**機能ごとのコードの規模**（code・comment・blank の行数）を計測するコマンドラインのツールです。
機能の起点から呼び出しをたどり、ソースの全行を機能と枠に割り振ります。割り振った合計がソース全体の行数と一致することを、実行のたびに正確な分数で確かめます。

Java と TypeScript は別々のツールで計測します。機能を書く[エントリポイント定義](docs/definition-format.md)の形式は共通です。

| 場所 | 対象 |
| --- | --- |
| [`java/`](java/) | Java（Maven・Gradle のマルチモジュール） |
| [`typescript/`](typescript/) | TypeScript（React・React Router の画面のアプリ） |

## ライセンス

[Apache License 2.0](LICENSE)
