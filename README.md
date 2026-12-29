# Feature Scale Analyzer（fsa）

ソースコードを読み、**機能ごとのコードの規模**（code・comment・blank の行数）を計測するコマンドラインのツールです。
機能の起点から呼び出しをたどり、ソースの全行を機能と枠に割り振ります。割り振った合計がソース全体の行数と一致することを、実行のたびに正確な分数で確かめます。

Java と TypeScript は別々のツールで計測します。機能を書く[エントリポイント定義](docs/definition-format.md)と、機能に入れない共通のコードを書く[基盤コード定義](docs/platform-format.md)の形式は共通です。

| 場所 | 対象 | 必要なもの | 文書 |
| --- | --- | --- | --- |
| [`java/`](java/) | Java（Maven・Gradle のマルチモジュール、Spring のアプリ） | Java 25 以上 | [使い方](java/README.md)・[仕様書](java/docs/specification.md) |
| [`typescript/`](typescript/) | TypeScript（React・React Router の画面のアプリ） | Node.js 24 以上 | [使い方](typescript/README.md)・[仕様書](typescript/docs/specification.md) |

## 使い方

機能と、その入口を YAML に書きます。

```yaml
schemaVersion: "1.0"
features:
  - featureId: ORDER
    description: 受注の登録と一覧
    entrypoints:
      - method: com.example.order.OrderController#place   # Java のメソッド
      - route: /orders                                    # TypeScript の画面のルート
```

それぞれのツールで計測します。

```sh
# Java
cd java
./gradlew bootJar
java -jar build/libs/feature-scale-analyzer-java-0.0.0.jar analyze \
  --project-root ../../my-app/backend --entrypoints ../../my-app/fsa.yaml

# TypeScript
cd typescript
npm ci
npm run build
node dist/fsa.mjs analyze \
  --project-root ../../my-app/frontend --entrypoints ../../my-app/fsa.yaml
```

どちらも `fsa-out/<実行 ID>/` に、人が読む `report.md` と、機械で読む `result/` を書きます。1 つの定義を両方で使うと、サーバーと画面の規模を同じ機能 ID で並べられます。

## 2 つのツールの違い

| | Java | TypeScript |
| --- | --- | --- |
| 数える単位 | メソッド | 関数（部品・フックを含む）・メソッド |
| 起点 | `method` | `route`・`unit` |
| 基盤の規則 | `file`・`class`・`method` | `file`・`unit` |
| 型・定数だけのファイル | 未到達 | 使う機能に割り振る |
| 計測の結果のデータ | `report.md`・JSON・JSONL・CSV | `report.md`（JSON は整合と未解決の呼び出しだけ） |
| 入口の候補を拾う・按分だけをやり直す | あり（`suggest-entrypoints`・`report`） | なし |

## ライセンス

[Apache License 2.0](LICENSE)
