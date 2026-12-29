# 機能別のコード規模

- 実行ID：<実行ID>
- ルールのバージョン：1.0
- ツールの版：<版>
- 開始時刻（UTC）：2026-01-02T03:04:05Z
- 按分方式：EQUAL_REACH
- 診断：未解決の呼び出し 11 件、解析不可のファイル 1 件

## 総量の整合

各機能の合計 ＋ 基盤・共通枠 ＋ 未到達・未帰属・解析不可の枠 ＝ 全体総量 が成り立つかを、code・comment・blank のそれぞれで確かめます。

| 区分 | 全体総量 | 行き先の合計 | 差 | 判定 |
|---|---:|---:|---:|---|
| code | 138 | 138.00 | 0 | OK |
| comment | 9 | 9.00 | 0 | OK |
| blank | 44 | 44.00 | 0 | OK |

総合の判定：OK（各機能の合計 ＋ 4つの枠 ＝ 全体総量 を、丸める前の正確な値で確かめています）

注記：表示は小数第2位で四捨五入しています。丸めのため、表示上の合計が全体総量と次のとおり違います（正確な値での整合の判定には影響しません）。

- code：表示上の合計 137.99、全体総量 138、差 0.01

## 機能別の規模

内訳は、直接到達（その機能だけが到達したメソッドの行）・按分で受け取った分（複数の機能で分けた行と、メソッド外の行）・暗黙の紐づけ（クラス単位で紐づけたメソッドの行と、メソッドのないファイルを、使う機能で等分した行）で、3つの和は機能の規模と等しくなります。表示は小数第2位で四捨五入しています。

| 機能 | code | comment | blank | 直接到達（code） | 按分で受け取った分（code） | 暗黙の紐づけ（code） | 到達したメソッド |
|---|---:|---:|---:|---:|---:|---:|---:|
| ORDER_FIND | 34.20 | 1.00 | 10.36 | 15.00 | 12.70 | 6.50 | 7 |
| ORDER_PLACE | 58.26 | 2.00 | 18.46 | 28.00 | 23.76 | 6.50 | 12 |
| STOCK_REPLENISH | 12.46 | 1.00 | 3.50 | 5.00 | 7.46 | 0.00 | 3 |

## 基盤・共通枠

基盤コード定義に当てはまった行で、機能には按分していません。規則ごとの行数です（1つの行は、定義に書いた順で最初に当てはまった規則に数えます。ファイル単位の規則を先に見ます）。

| 規則 | code | comment | blank |
|---|---:|---:|---:|
| common-clock | 8.00 | 1.00 | 4.00 |
| 合計 | 8.00 | 1.00 | 4.00 |

## 未到達・未帰属・解析不可の枠

未到達はどの機能も到達しないメソッドとそのファイルのメソッド外の行と、どの機能も使わないファイル（メソッドのないもの）の行、未帰属はどのメソッドにも型にも属さない行（ファイル末尾のコメントなど）、解析不可は構文を解析できなかったファイルのすべての行です。

| 枠 | code | comment | blank |
|---|---:|---:|---:|
| 未到達（UNREACHED） | 20.07 | 3.00 | 6.68 |
| 未帰属（UNATTRIBUTED） | 0.00 | 0.00 | 0.00 |
| 解析不可（UNPARSED） | 5.00 | 1.00 | 1.00 |

## 要確認

### 未解決の呼び出し

| 理由 | 件数 |
|---|---:|
| NOT_IN_SOURCE | 3 |
| RECEIVER_UNKNOWN | 8 |

#### NOT_IN_SOURCE（3 件）

| ファイル | 行 | 呼び出し元 | 式 |
|---|---:|---|---|
| src/main/java/com/example/shop/order/JdbcOrderRepository.java | 17 | com.example.shop.order.JdbcOrderRepository#save(com.example.shop.order.Order) | jdbc.sql("insert into orders (item, quantity) values (?, ?)") |
| src/main/java/com/example/shop/order/JdbcOrderRepository.java | 26 | com.example.shop.order.JdbcOrderRepository#find(long) | jdbc.sql("select * from orders where id = ?") |
| src/main/java/com/example/shop/order/JdbcOrderRepository.java | 34 | com.example.shop.order.JdbcOrderRepository#delete(long) | jdbc.sql("delete from orders where id = ?") |

#### RECEIVER_UNKNOWN（8 件）

| ファイル | 行 | 呼び出し元 | 式 |
|---|---:|---|---|
| src/main/java/com/example/shop/order/JdbcOrderRepository.java | 18 | com.example.shop.order.JdbcOrderRepository#save(com.example.shop.order.Order) | jdbc.sql("insert into orders (item, quantity) values (?, ?)") .param(order.item()) |
| src/main/java/com/example/shop/order/JdbcOrderRepository.java | 19 | com.example.shop.order.JdbcOrderRepository#save(com.example.shop.order.Order) | jdbc.sql("insert into orders (item, quantity) values (?, ?)") .param(order.item()) .param(order.quantity()) |
| src/main/java/com/example/shop/order/JdbcOrderRepository.java | 20 | com.example.shop.order.JdbcOrderRepository#save(com.example.shop.order.Order) | jdbc.sql("insert into orders (item, quantity) values (?, ?)") .param(order.item()) .param(order.quantity()) .update() |
| src/main/java/com/example/shop/order/JdbcOrderRepository.java | 27 | com.example.shop.order.JdbcOrderRepository#find(long) | jdbc.sql("select * from orders where id = ?") .param(id) |
| src/main/java/com/example/shop/order/JdbcOrderRepository.java | 28 | com.example.shop.order.JdbcOrderRepository#find(long) | jdbc.sql("select * from orders where id = ?") .param(id) .query(Order.class) |
| src/main/java/com/example/shop/order/JdbcOrderRepository.java | 29 | com.example.shop.order.JdbcOrderRepository#find(long) | jdbc.sql("select * from orders where id = ?") .param(id) .query(Order.class) .single() |
| src/main/java/com/example/shop/order/JdbcOrderRepository.java | 34 | com.example.shop.order.JdbcOrderRepository#delete(long) | jdbc.sql("delete from orders where id = ?").param(id) |
| src/main/java/com/example/shop/order/JdbcOrderRepository.java | 34 | com.example.shop.order.JdbcOrderRepository#delete(long) | jdbc.sql("delete from orders where id = ?").param(id).update() |

### 解析できなかったファイル

| ファイル | 理由 |
|---|---|
| src/main/java/com/example/shop/common/Broken.java | (line 5,col 13) Parse error. Found "{", expected one of  ")" "@" "_" "abstract" "assert" "boolean" "byte" "char" "default" "double" "enum" "exports" "final" "float" "int" "long" "module" "native" "non… |

## 算出方法

- 計測の規則：行は cloc と同じ決まりで code・comment・blank に分け、メソッドの中・メソッド外・未帰属に分けて数えました。
- 按分の方式：EQUAL_REACH（メソッドの行を、到達した機能の数で均等に分けました）
- ルールのバージョン：1.0
- csv：先頭に ' を付けた値はありません。

### 使った設定

| 設定 | 値 | 出どころ |
|---|---|---|
| projectRoot | <shop> | argument |
| entrypoints | <shop>/entrypoints.yaml | argument |
| platform | <shop>/platform.yaml | argument |
| config |  | default |
| outputDir | <work>/out | argument |
| format | jsonl,json,csv,md | argument |
| allocation | EQUAL_REACH | default |
| rulesetVersion | 1.0 | default |
| lang | ja | default |
| includeTests | false | default |
| modules |  | default |
| excludeModules |  | default |
| exclude |  | default |
| classpath |  | default |
