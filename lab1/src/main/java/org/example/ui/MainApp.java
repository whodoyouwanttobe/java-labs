package org.example.ui;

import javafx.application.Application;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import org.example.csv.CsvLoader;
import org.example.csv.CsvParseException;
import org.example.csv.CsvSaver;
import org.example.model.Contact;
import org.example.model.CorporateContact;
import org.example.model.Editable;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public class MainApp extends Application {

    private static final int MAX_ERRORS_SHOWN = 20;

    private final ObservableList<Contact> rows = FXCollections.observableArrayList();
    private Stage stage;
    private final ContactTable table = new ContactTable(rows);
    private final Button editButton = new Button("Изменить");
    private final Label statusLabel = new Label("Готово");

    @Override
    public void start(Stage stage) {
        this.stage = stage;
        table.getSelectionModel().selectedItemProperty().addListener(
                (obs, oldValue, selected) -> editButton.setDisable(!(selected instanceof Editable)));

        BorderPane root = new BorderPane();
        root.setTop(createButtonBar());
        root.setCenter(table);
        root.setBottom(createStatusBar());

        stage.setTitle("Справочник контактов");
        stage.setScene(new Scene(root, 980, 560));
        stage.show();
    }

    private HBox createButtonBar() {
        Button loadButton = new Button("Загрузить CSV");
        loadButton.setOnAction(e -> loadCsv());
        Button saveButton = new Button("Сохранить CSV");
        saveButton.setOnAction(e -> saveCsv());
        Button addButton = new Button("Добавить");
        addButton.setOnAction(e -> addContact());
        editButton.setOnAction(e -> editContact());
        editButton.setDisable(true);
        Button deleteButton = new Button("Удалить");
        deleteButton.setOnAction(e -> deleteContact());

        HBox buttonBar = new HBox(8, loadButton, saveButton, addButton, editButton, deleteButton);
        buttonBar.setAlignment(Pos.CENTER_LEFT);
        buttonBar.setPadding(new Insets(8));
        return buttonBar;
    }

    private HBox createStatusBar() {
        HBox statusBar = new HBox(10, statusLabel);
        statusBar.setAlignment(Pos.CENTER_LEFT);
        statusBar.setPadding(new Insets(5, 8, 5, 8));
        return statusBar;
    }

    private void loadCsv() {
        File file = csvChooser().showOpenDialog(stage);
        if (file == null) {
            return;
        }
        List<Contact> loaded = new ArrayList<>();
        try {
            List<CsvParseException> errors = new CsvLoader().load(file.toPath(), loaded);
            rows.setAll(loaded);
            statusLabel.setText("Загружено контактов: " + rows.size());
            if (!errors.isEmpty()) {
                showLoadErrors(errors);
            }
        } catch (IOException e) {
            Alerts.error("Ошибка чтения файла: " + e.getMessage());
        }
    }

    private void showLoadErrors(List<CsvParseException> errors) {
        String text = "Пропущено строк: " + errors.size() + "\n";
        for (int i = 0; i < errors.size() && i < MAX_ERRORS_SHOWN; i++) {
            CsvParseException error = errors.get(i);
            text += "Строка " + error.getLineNumber() + ": " + error.getMessage() + " [" + error.getErrorCode() + "]\n";
        }
        Alerts.warning(text);
    }

    private void saveCsv() {
        if (rows.isEmpty()) {
            Alerts.error("Справочник пуст, нечего сохранять");
            return;
        }
        FileChooser chooser = csvChooser();
        chooser.setInitialFileName("contacts.csv");
        File file = chooser.showSaveDialog(stage);
        if (file == null) {
            return;
        }
        try {
            new CsvSaver().save(file.toPath(), rows);
            statusLabel.setText("Сохранено в " + file.getName());
        } catch (IOException e) {
            Alerts.error("Ошибка сохранения: " + e.getMessage());
        }
    }

    private FileChooser csvChooser() {
        FileChooser chooser = new FileChooser();
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV", "*.csv"));
        return chooser;
    }

    private void addContact() {
        new ContactDialog(null).showAndWait().ifPresent(contact -> {
            rows.add(contact);
            table.getSelectionModel().select(contact);
            statusLabel.setText("Добавлен " + contact.getName());
        });
    }

    private void editContact() {
        Contact selected = table.getSelectionModel().getSelectedItem();
        if (!(selected instanceof Editable)) {
            return;
        }
        new ContactDialog((CorporateContact) selected).showAndWait().ifPresent(changed -> {
            int index = rows.indexOf(selected);
            if (index >= 0) {
                rows.set(index, changed);
                table.getSelectionModel().select(changed);
                statusLabel.setText("Изменён " + changed.getName());
            }
        });
    }

    private void deleteContact() {
        Contact selected = table.getSelectionModel().getSelectedItem();
        if (selected == null || !Alerts.confirm("Удалить " + selected.getName() + "?")) {
            return;
        }
        rows.remove(selected);
        statusLabel.setText("Удалён " + selected.getName());
    }
}

