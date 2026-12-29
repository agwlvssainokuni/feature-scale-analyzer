# fsa（TypeScript 版）

TypeScript のプログラムの**機能ごとのコードの規模**（code・comment・blank の行数）を数えるコマンドラインのツールです。主に、React と React Router で作った画面のアプリを対象にします。

機能を画面のルートか関数で定義すると、そこから呼び出しをたどり、ソースの全行を機能に割り振ります。複数の機能が使うコードは、使う機能の数で等しく分けるか、呼び出しの数の比で分けます。型・定数・画面の文言も、使う機能に割り振ります。

- **総量が合います**：「各機能の合計 ＋ 未到達などの枠 ＝ ソース全体の行数」を、実行のたびに正確な分数で確かめます。
- **推測しません**：呼び出し先が決まらないところは、未解決としてレポートに並べます。
- **手元だけで終わります**：解析するプロジェクトは読むだけで、ビルドもせず、コードや結果を外部へ送りません。

## 使い方

Node.js 24 以上が要ります。`typescript/` で、1 つのファイル `dist/fsa.mjs` にビルドします。

```sh
npm ci
npm run build
```

付属の小さなアプリで試せます。

```sh
node dist/fsa.mjs analyze \
  --project-root samples/shop \
  --entrypoints samples/shop/entrypoints.yaml
```

`fsa-out/<実行 ID>/report.md` に、次のような表ができます（列は一部です）。同じ値を、`result/` に CSV と JSONL でも書きます。

| 機能 | 説明 | code | comment | blank | 到達した単位 |
| --- | --- | ---: | ---: | ---: | ---: |
| CUSTOMERS | 顧客の一覧 | 40.38 | 3.50 | 7.25 | 7 |
| ORDERS | 受注の一覧と CSV の出力 | 53.63 | 4.50 | 10.25 | 9 |

### 自分のプロジェクトを測る

1. 測るプロジェクトの依存を入れておきます（`npm ci` など）。型の情報がないと、たどれない呼び出しが増えます。
2. 画面のルートを拾い、機能の定義のひな形を作ります（手で書き始めてもかまいません）。

   ```sh
   node dist/fsa.mjs suggest-entrypoints --project-root ../../my-app --output my-app.yaml
   ```

3. ひな形の機能 ID と説明を直し、同じ機能のルートをまとめます。Java 版と共通の形式で、すべての項目は[エントリポイント定義の形式](../docs/definition-format.md)にあります。

   ```yaml
   schemaVersion: "1.0"
   features:
     - featureId: orders
       description: 受注の一覧と詳細
       entrypoints:
         - route: /orders                                  # 画面のルート
         - route: /orders/:id
         - unit: src/features/orders/exportCsv.ts#exportCsv  # 関数（<相対パス>#<名前>）
   ignoredRoutes:              # わざとどの機能にも入れないルート
     - "*"
   excludes:                   # 数えないファイル
     - e2e/**
     - vite.config.ts
   ```

4. `tsconfig.json` のあるディレクトリを `--project-root` に指定して実行します。

   ```sh
   node dist/fsa.mjs analyze --project-root ../../my-app --entrypoints my-app.yaml
   ```

5. 按分の方式や基盤の範囲を変えるときは、ソースを読み直さずに出力だけをやり直せます。

   ```sh
   node dist/fsa.mjs report --run-dir fsa-out/<実行 ID> --allocation CALL_COUNT --platform platform.yaml
   ```

### `analyze` の引数

| 引数 | 意味 | 既定 |
| --- | --- | --- |
| `--project-root` | 解析するプロジェクトのディレクトリ（必須） | |
| `--entrypoints` | 機能の定義の YAML か JSON（必須） | |
| `--platform` | 基盤コード定義の YAML・JSON・CSV | なし |
| `--output-dir` | 出力先 | `./fsa-out` |
| `--format` | 出力の形式。`jsonl`・`json`・`csv`・`md` をカンマで並べる | `jsonl,csv,md` |
| `--allocation` | 複数の機能が使うコードの分け方。`EQUAL_REACH`（等分）か `CALL_COUNT`（呼び出しの数の比） | `EQUAL_REACH` |
| `--exclude` | 数えないファイルの glob。何度でも書ける | なし |

終了コードは、0 が正常、1 が入力の誤り、2 が総量の不一致、3 が内部エラーです。

定義の例が [`samples/`](samples/) にあります。

| 見本 | 測るもの |
| --- | --- |
| `shop` | 付属の小さなアプリ。ソースも入っている |
| `mastermeister6`・`mastersmith3` | 実際のアプリの画面。定義だけで、ソースは別のリポジトリ |
| `self-analysis` | このツール自身 |

`self-analysis` 以外には、アプリの枠を分ける `platform.yaml` もあります。自分自身は次のように測れます。

```sh
node dist/fsa.mjs analyze --project-root . --entrypoints samples/self-analysis/entrypoints.yaml
```

### ほかの場所で使う

`fsa.mjs` は、どの OS でも同じファイルです。動かすには `typescript` だけが要ります。型を調べるコンパイラが OS ごとの実行ファイルなので、`fsa.mjs` には含めていません。

- **ファイルを置いて使う**：`dist/fsa.mjs` を置いたディレクトリで、`typescript` を入れます。版は合わせてください。

  ```sh
  npm install typescript@7.1.2
  node fsa.mjs analyze --project-root <対象> --entrypoints <定義>
  ```

- **パッケージで使う**：`npm pack` で作った `.tgz` を入れると、`typescript` も一緒に入り、`fsa` コマンドで動きます。

  ```sh
  npm install ./feature-scale-analyzer-typescript-0.0.0.tgz
  npx fsa analyze --project-root <対象> --entrypoints <定義>
  ```

## 基盤コード定義

アプリの枠や共通の部品など、どの機能の規模にも入れないコードを書き、`--platform` で渡します。Java 版と共通の形式で、すべての書き方は[基盤コード定義の形式](../docs/platform-format.md)にあります。

```yaml
schemaVersion: "1.0"
rules:
  - id: app
    file: "src/app/**"                      # ファイル（glob）
  - unit: src/components/Layout.tsx#Layout  # 関数
```

## 結果の見方

まず、レポートの次の 2 か所を確かめてください。

- **4 章の「未到達のファイル」**：どの機能からも届かなかったコードです。使っていないコードのほか、アプリの枠（共通のレイアウトなど）や、割り当て漏れの画面のコードも入ります。アプリの枠は、[基盤コード定義](#基盤コード定義)に書くと分けられます。
- **5 章の「要確認」**：割り当て漏れのルート、見つからなかった起点、呼び出し先を決められなかったところです。定義を直して測り直すと、未到達が減ります。

読めないルートの書き方などの制限は、仕様書の[制限](docs/specification.md#15-制限)にあります。

表計算ソフトで見るときは、`result/features.csv`（機能ごと）と `result/shares.csv`（どのファイルのどの関数が、どの機能へ何行入ったか）が使えます。

## 文書

- [仕様書](docs/specification.md)：数え方、出力の形式、警告、制限
- [エントリポイント定義の形式](../docs/definition-format.md)・[基盤コード定義の形式](../docs/platform-format.md)

## 開発

```sh
npm run typecheck   # 型の確かめ
npm test            # テスト
npm run build       # 1 つのファイルにまとめる（dist/fsa.mjs）
```

ビルドしなくても、`node src/cli.ts analyze …` でソースのまま動かせます。

## ライセンス

[Apache License 2.0](../LICENSE)

ビルドした `fsa.mjs` には [yaml](https://eemeli.org/yaml/)（ISC License）を含みます。
