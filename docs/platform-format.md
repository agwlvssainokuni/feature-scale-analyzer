# 基盤コード定義の形式

共通の部品やアプリの枠など、**どの機能の規模にも入れないコード**を決めるファイルです。Java 版と TypeScript 版で同じ形式を使い、`--platform` で渡します。

```yaml
schemaVersion: "1.0"
rules:
  - id: common                                        # 任意。省くと rule-<並びの番号>
    file: "**/common/**"                              # ファイル
  - class: { package: com.example.support }           # Java の型
  - class: { fqcn: "com.example.Outer$Inner" }
  - class: { suffix: Util }
  - class: { annotation: org.springframework.context.annotation.Configuration }
  - method: com.example.order.OrderService#audit      # Java のメソッド
  - unit: src/app/Layout.tsx#Layout                   # TypeScript の関数
```

CSV（`.csv`）でも書けます。

```csv
id,granularity,matchBy,pattern
common,FILE,GLOB,**/common/**
,CLASS,SUFFIX,Util
,METHOD,SIGNATURE,"com.example.order.OrderService#audit(java.lang.String,int)"
,UNIT,SIGNATURE,src/app/Layout.tsx#Layout
```

## 規則

1 つの規則には、次のどれか 1 つだけを書きます。

| YAML・JSON | CSV | 使うツール | 当てはまるもの |
| --- | --- | --- | --- |
| `file` | `FILE,GLOB` | 両方 | 対象ルートからの相対パスが glob に当てはまるファイル。書き方は[エントリポイント定義の glob](definition-format.md#glob) と同じ |
| `class.package` | `CLASS,PACKAGE` | Java | そのパッケージと、その下のパッケージの型 |
| `class.fqcn` | `CLASS,FQCN` | Java | その型と、その入れ子の型 |
| `class.suffix` | `CLASS,SUFFIX` | Java | 単純名がその文字列で終わる型 |
| `class.annotation` | `CLASS,ANNOTATION` | Java | そのアノテーションが直接付いた型 |
| `method` | `METHOD,SIGNATURE` | Java | エントリポイント定義の `method` と同じ書き方で当てはまるメソッド |
| `unit` | `UNIT,SIGNATURE` | TypeScript | エントリポイント定義の `unit` と同じ書き方の関数 1 つ |

- `id` は英数字・`_`・`-` の 1〜64 文字で、省いたときに振るものも含めて一意にします。
- 複数の規則に当てはまる行は、1 つの規則にだけ数えます。`file` の規則を先に見て、同じ種類の中では書いた順で最初のものにします。
- `file` の規則は、ファイルのすべての行に当てはまります。`class`・`method`・`unit` の規則は、メソッドか関数の行に当てはまり、その外の行は、ファイルの中の比率で基盤の枠にも分かれます。
- メソッドが 1 つもない Java のファイル（record・enum・定数だけなど）は、最上位の型が `class` の規則に当てはまれば基盤に入ります。関数が 1 つもない TypeScript のファイルは、`file` の規則で指定します。
- 到達は変わりません。基盤のコードを通った先も、機能のものとしてたどります。

## 1 つのファイルを両方で使う

- それぞれのツールは、`file` と自分の言語の規則だけを使います。ほかの言語の規則は、キーと、値が空でない文字列であることだけを確かめて読み飛ばします。省いた `id` の番号には数えるので、2 つの結果で同じ規則は同じ `id` になります。
- 使う規則が 1 つもなければ、定義の取り違えとみなして入力の誤りにします。規則が 0 件（`rules: []`）なら誤りではありません。

## ファイルの決まり

- YAML と JSON の決まりは、[エントリポイント定義](definition-format.md#ファイルの決まり)と同じです。
- CSV は、最初の行に `id,granularity,matchBy,pattern` と書き、カンマや二重引用符を含む値を二重引用符で囲みます。空の行は読み飛ばします。
