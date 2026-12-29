# fsa（Java 版）

Java のプロジェクトの**機能ごとのコードの規模**（code・comment・blank の行数）を数えるコマンドラインのツールです。Maven と Gradle のマルチモジュール、Spring のアプリに対応します。

機能を入口のメソッドで定義すると、そこから呼び出しをたどり、ソースの全行を機能に割り振ります。複数の機能が使うメソッドは、機能の間で分けます。メソッドのない record・enum・定数などのファイルも、使う機能に割り振ります。どの機能にも入れたくない共通のコードは、「基盤」の枠に分けて数えられます。

- **総量が合います**：「各機能の合計 ＋ 基盤・未到達などの枠 ＝ ソース全体の行数」を、実行のたびに正確な分数で確かめます。
- **推測しません**：呼び出し先が決まらないところは、未解決としてレポートに並べます。
- **手元だけで終わります**：解析するプロジェクトは読むだけで、ビルドもせず、コードや結果を外部へ送りません。

## 使い方

Java 25 以上が要ります。`java/` で実行可能 JAR を作ります。

```sh
./gradlew bootJar
```

以下では `java -jar build/libs/fsa.jar` を `fsa` と書きます。

付属の小さなアプリで試せます。

```sh
fsa analyze \
  --project-root samples/shop \
  --entrypoints samples/shop/entrypoints.yaml \
  --platform samples/shop/platform.yaml
```

`fsa-out/<実行 ID>/report.md` に、次のような表ができます（列は一部です）。

| 機能 | code | comment | blank | 到達したメソッド |
|---|---:|---:|---:|---:|
| ORDER_FIND | 34.20 | 1.00 | 10.36 | 7 |
| ORDER_PLACE | 58.26 | 2.00 | 18.46 | 12 |
| STOCK_REPLENISH | 12.46 | 1.00 | 3.50 | 3 |

### 自分のプロジェクトを測る

1. 入口のメソッドの候補を拾い、定義のひな形を作ります。Spring のリクエストマッピング、イベントリスナー、定期実行、`CommandLineRunner`・`ApplicationRunner` を探します。

   ```sh
   fsa suggest-entrypoints --project-root ../../my-app --output my-app.yaml
   ```

2. ひな形の機能 ID と説明を直し、同じ機能の入口をまとめます。TypeScript 版と共通の形式で、すべての項目は[エントリポイント定義の形式](../docs/definition-format.md)にあります。

   ```yaml
   schemaVersion: "1.0"
   features:
     - featureId: ORDER
       description: 受注の登録と取り消し
       entrypoints:
         - method: com.example.order.OrderController#place(com.example.order.OrderForm)
         - method: com.example.order.OrderController#cancel   # 引数を省くと、同じ名前のすべて
   ```

3. 解析します。依存 JAR を `--classpath` で渡すと、たどれる呼び出しが増えます。

   ```sh
   fsa analyze --project-root ../../my-app --entrypoints my-app.yaml --classpath ../../my-app/build/deps
   ```

4. 按分の方式や基盤の範囲を変えるときは、ソースを読み直さずに出力だけをやり直せます。

   ```sh
   fsa report --run-dir fsa-out/<実行 ID> --allocation CALL_COUNT --platform platform.yaml
   ```

### `analyze` の引数

| 引数 | 意味 | 既定 |
|---|---|---|
| `--project-root` | 解析するプロジェクトのディレクトリ（必須） | |
| `--entrypoints` | エントリポイント定義の YAML か JSON（必須） | |
| `--platform` | 基盤コード定義の YAML・JSON・CSV | なし |
| `--classpath` | 依存 JAR か、JAR のあるディレクトリ。OS のパスの区切りで並べる | なし |
| `--allocation` | 按分の方式。`EQUAL_REACH`（到達した機能で等分）か `CALL_COUNT`（呼び出しの数で重み付け） | `EQUAL_REACH` |
| `--module`・`--exclude-module` | 対象にする・外すモジュール。何度でも書ける | すべて |
| `--exclude` | 数えないファイルの glob。何度でも書ける。ビルドの出力先の `build`・`target` は、書かなくても数えない | なし |
| `--include-tests` | `src/test` などのテストのコードも数える | 数えない |
| `--output-dir` | 出力先 | `./fsa-out` |
| `--format` | `jsonl`・`json`・`csv`・`md` をカンマで並べる | `jsonl,csv,md` |
| `--lang` | レポートと表示の言語。`ja` か `en` | `ja` |
| `--config` | 上の設定を書いたファイル。引数の方が優先 | なし |
| `--verbose` | 詳しいログを標準エラーに出す | |

終了コードは、0 が正常、1 が入力の誤り、2 が総量の不一致、3 が内部エラーです。

### 定義の例

[`samples/`](samples/) にあります。

| 見本 | 測るもの |
|---|---|
| `shop` | 付属の小さなアプリ。ソースも入っている |
| `mastermeister6`・`mastersmith3` | 実際のアプリのサーバー。定義だけで、ソースは別のリポジトリ。機能 ID は、画面を測る TypeScript 版の見本と同じ |
| `self-analysis` | このツール自身 |

自分自身は次のように測れます。

```sh
./gradlew bootJar selfAnalysisClasspath
fsa analyze --config samples/self-analysis/fsa.yaml
```

## 基盤コード定義

どの機能の規模にも入れない共通のコードを書きます。ファイル・クラス・メソッドの単位で指定できます。TypeScript 版と共通の形式で、すべての書き方は[基盤コード定義の形式](../docs/platform-format.md)にあります。

```yaml
schemaVersion: "1.0"
rules:
  - id: common
    file: "**/common/**"                             # ファイル（glob）
  - class: { package: com.example.support }          # クラス：package・fqcn・suffix・annotation のどれか 1 つ
  - class: { suffix: Util }
  - method: com.example.order.OrderService#audit     # メソッド
```

## 結果の見方

まず、レポートの次の 2 か所を確かめてください。

- **未到達の枠**：どの機能からも届かなかったコードです。使っていないコードのほか、入口の書き漏れや、フレームワークから呼ばれるコードも入ります。`result/shares.csv` の `UNREACHED` の行で、どのメソッドかが分かります。
- **要確認の未解決の呼び出し**：呼び出し先を決められなかったところです。`NOT_IN_SOURCE` や `RECEIVER_UNKNOWN` が多いときは、`--classpath` に依存 JAR を渡すと減ります。ライブラリへの呼び出しなら、決まらなくても機能の規模は変わりません。

## 文書

- [仕様書](docs/specification.md)：数え方、出力の形式、診断、制限
- [エントリポイント定義の形式](../docs/definition-format.md)・[基盤コード定義の形式](../docs/platform-format.md)

## 開発

```sh
./gradlew test      # テスト
./gradlew bootJar   # 実行可能 JAR
```

## ライセンス

[Apache License 2.0](../LICENSE)
