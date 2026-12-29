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

それぞれのツールで計測します。ソースからビルドするほか、[Releases](https://github.com/agwlvssainokuni/feature-scale-analyzer/releases) にある版も使えます（[下](#公開した版を使う)）。

```sh
# Java
cd java
./gradlew bootJar
java -jar build/libs/fsa.jar analyze \
  --project-root ../../my-app/backend --entrypoints ../../my-app/fsa.yaml

# TypeScript
cd typescript
npm ci
npm run build
node dist/fsa.mjs analyze \
  --project-root ../../my-app/frontend --entrypoints ../../my-app/fsa.yaml
```

どちらも `fsa-out/<実行 ID>/` に、人が読む `report.md` と、機械で読む `result/` を書きます。1 つの定義を両方で使うと、サーバーと画面の規模を同じ機能 ID で並べられます。

### 公開した版を使う

[Releases](https://github.com/agwlvssainokuni/feature-scale-analyzer/releases) の版ごとに、Java 版の `fsa.jar` と、TypeScript 版の `fsa.tgz` があります。使うほうを、同じ名前の `.sha256` と一緒にダウンロードします。

```sh
shasum -a 256 -c fsa.jar.sha256 fsa.tgz.sha256   # Linux では sha256sum -c

java -jar fsa.jar --version          # Java

npm install --global ./fsa.tgz       # TypeScript。fsa コマンドが入る
fsa --version
```

## 2 つのツールの違い

| | Java | TypeScript |
| --- | --- | --- |
| 数える単位 | メソッド | 関数（部品・フックを含む）・メソッド |
| 起点 | `method` | `route`・`unit` |
| 基盤の規則 | `file`・`class`・`method` | `file`・`unit` |
| 使う機能のない、型・定数だけのファイル | 未到達 | 単位なし（専用の枠） |
| `suggest-entrypoints` が拾う入口 | Spring のリクエストマッピングなど | React Router のルート |

## 開発

`main` への push と pull request のたびに、両方のツールのテストと見本の計測を、Linux・macOS・Windows の GitHub Actions で動かします（[`ci.yml`](.github/workflows/ci.yml)）。

リリースの手順は次のとおりです。

1. 版を直して `main` に push します。2 つのツールで同じ版にします。
   - Java：`java/build.gradle.kts` の `version`
   - TypeScript：`typescript/` で `npm version --no-git-tag-version <版>` を実行し、`src/core/version.ts` も同じ版にします。
   - 文書：両方の `docs/specification.md` の冒頭と、`typescript/README.md` の `.tgz` の名前
2. `v<版>` のタグを付けて push します（例：`git tag v0.1.0 && git push origin v0.1.0`）。タグと版が違えば止まり、テストが通れば Releases に公開します（[`release.yml`](.github/workflows/release.yml)）。

## ライセンス

[Apache License 2.0](LICENSE)
