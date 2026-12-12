package org.example.ui;

import javafx.beans.property.SimpleStringProperty;
import javafx.collections.ObservableList;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import org.example.client.ContactEventDto;

import java.util.Locale;
import java.util.function.Function;

/** Панель журнала изменений: кто и когда менял справочник. */
public class EventTable extends TableView<ContactEventDto> {

    public EventTable(ObservableList<ContactEventDto> rows) {
        super(rows);
        addColumn("Время", 70, ContactEventDto::time);
        addColumn("Событие", 95, event -> event.kind().toLowerCase(Locale.ROOT));
        addColumn("Имя", 190, event -> event.name() == null ? "—" : event.name());
        addColumn("Детали", 240, ContactEventDto::details);
        setPlaceholder(new Label("Изменений пока нет"));
    }

    private void addColumn(String title, double width, Function<ContactEventDto, String> getter) {
        TableColumn<ContactEventDto, String> column = new TableColumn<>(title);
        column.setPrefWidth(width);
        column.setCellValueFactory(data -> new SimpleStringProperty(getter.apply(data.getValue())));
        getColumns().add(column);
    }
}
