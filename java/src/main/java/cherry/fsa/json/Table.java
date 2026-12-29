package cherry.fsa.json;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** 1 件のデータを、名前つきの値の並びに変える決まり。JSON の項目の順と csv の列の順を 1 か所で決める。 */
public final class Table<T> {

    public record Column<T>(String name, Function<? super T, ?> value) {}

    private final List<Column<T>> columns = new ArrayList<>();

    public Table<T> column(String name, Function<? super T, ?> value) {
        columns.add(new Column<>(name, value));
        return this;
    }

    public List<Column<T>> columns() {
        return List.copyOf(columns);
    }

    public Map<String, Object> row(T item) {
        Map<String, Object> row = new LinkedHashMap<>();
        columns.forEach(column -> row.put(column.name(), column.value().apply(item)));
        return row;
    }
}
