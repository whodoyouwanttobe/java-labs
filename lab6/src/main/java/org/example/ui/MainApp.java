package org.example.ui;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import org.example.client.ApiClient;
import org.example.client.ApiException;
import org.example.client.ContactDto;
import org.example.client.HttpApiClient;
import org.example.csv.CsvParseException;
import org.example.io.Serializer;
import org.example.model.Contact;
import org.example.model.CorporateContact;
import org.example.model.Editable;
import org.example.store.ContactStore;
import org.example.store.DuplicateKeyException;
import org.example.tasks.ExportTask;
import org.example.tasks.ImportTask;
import org.example.tasks.LoadCsvTask;
import org.example.tasks.SaveCsvTask;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public class MainApp extends Application {

    private static final int MAX_TRIE_NODES = 300;
    private static final int MAX_GENERATE = 1_000_000;
    private static final int MAX_ERRORS_SHOWN = 20;
    private static final int MAX_FETCH = 100_000;

    private final ApiClient client = new HttpApiClient(System.getProperty("api.url", "http://localhost:8080"));
    private final ExecutorService network = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "api-client");
        thread.setDaemon(true);
        return thread;
    });
    private final AtomicBoolean refreshInFlight = new AtomicBoolean();
    private final AtomicBoolean refreshQueued = new AtomicBoolean();
    private final ObservableList<Contact> rows = FXCollections.observableArrayList();
    private ContactStore mirror = new ContactStore();
    private boolean serverWarningShown;
    private String lastKey;

    private Stage stage;
    private final ContactTable table = new ContactTable(rows);
    private final TriePane triePane = new TriePane();
    private final TextField searchField = new TextField();
    private final TextField prefixField = new TextField();
    private final TextField countField = new TextField("1000");
    private final Label foundLabel = new Label();
    private final Button editButton = new Button("Изменить");
    private final HBox buttonBar = new HBox(8);
    private final HBox searchBar = new HBox(8);
    private final StatusBarView statusBar = new StatusBarView();
    private final TaskRunner runner = new TaskRunner(statusBar, busy -> {
        buttonBar.setDisable(busy);
        searchBar.setDisable(busy);
        statusBar.setCancelEnabled(busy);
    });

    @Override
    public void stop() {
        network.shutdownNow();
    }

    @Override
    public void start(Stage stage) {
        this.stage = stage;
        runner.setOnCancelled(() -> {
            refresh();
            statusBar.setStatus("Операция отменена");
        });
        runner.setOnError(error -> {
            statusBar.setStatus("Ошибка");
            Alerts.error(error.getMessage());
        });
        watchSelection();
        createButtonBar();
        createSearchBar();

        SplitPane center = new SplitPane(table, triePane);
        center.setDividerPositions(0.6);

        VBox top = new VBox(8, buttonBar, searchBar);
        top.setPadding(new Insets(8));

        BorderPane root = new BorderPane();
        root.setTop(top);
        root.setCenter(center);
        root.setBottom(statusBar.getRoot());

        stage.setTitle("Справочник контактов");
        stage.setScene(new Scene(root, 1280, 720));
        stage.show();
        refresh();
    }

    private void watchSelection() {
        table.getSelectionModel().selectedItemProperty().addListener((obs, oldValue, selected) -> {
            editButton.setDisable(!(selected instanceof Editable));
            if (selected != null) {
                lastKey = selected.getName();
                drawTrie();
            }
        });
    }

    private void createButtonBar() {
        Button loadButton = new Button("Загрузить CSV");
        loadButton.setOnAction(e -> loadCsv());
        Button saveButton = new Button("Сохранить CSV");
        saveButton.setOnAction(e -> saveCsv());
        Button importButton = new Button("Импорт");
        importButton.setOnAction(e -> importFile());
        Button exportButton = new Button("Экспорт");
        exportButton.setOnAction(e -> exportFile());
        Button addButton = new Button("Добавить");
        addButton.setOnAction(e -> addContact());
        editButton.setOnAction(e -> editContact());
        editButton.setDisable(true);
        Button deleteButton = new Button("Удалить");
        deleteButton.setOnAction(e -> deleteContact());
        Button refreshButton = new Button("Обновить");
        refreshButton.setOnAction(e -> {
            refresh();
            statusBar.setStatus("Обновлено");
        });

        buttonBar.getChildren().addAll(loadButton, saveButton, importButton, exportButton,
                addButton, editButton, deleteButton, refreshButton);
        buttonBar.setAlignment(Pos.CENTER_LEFT);
    }

    private void createSearchBar() {
        searchField.setPromptText("Полное имя");
        searchField.setOnAction(e -> findContact());
        Button findButton = new Button("Найти");
        findButton.setOnAction(e -> findContact());

        prefixField.setPromptText("Начало имени");
        prefixField.textProperty().addListener((obs, oldValue, newValue) -> refresh());

        countField.setPrefColumnCount(7);
        Button generateButton = new Button("Сгенерировать");
        generateButton.setOnAction(e -> generate());

        searchBar.getChildren().addAll(new Label("Поиск:"), searchField, findButton,
                new Label("Префикс:"), prefixField, foundLabel,
                new Label("Количество:"), countField, generateButton);
        searchBar.setAlignment(Pos.CENTER_LEFT);
    }

    private void loadCsv() {
        File file = csvChooser().showOpenDialog(stage);
        if (file == null) {
            return;
        }
        ContactStore parsed = new ContactStore();
        LoadCsvTask task = new LoadCsvTask(file.toPath(), parsed);
        runner.setOnSuccess(() -> {
            try {
                int saved = client.replaceAll(toDtos(parsed.toArray()));
                lastKey = null;
                refresh();
                statusBar.setStatus("Загружено контактов: " + saved);
                if (!task.getValue().isEmpty()) {
                    showLoadErrors(task.getValue());
                }
            } catch (ApiException error) {
                Alerts.error(error.getMessage());
            }
        });
        runner.run(task);
    }

    private void showLoadErrors(List<CsvParseException> errors) {
        StringBuilder text = new StringBuilder("Пропущено строк: " + errors.size() + "\n");
        for (int i = 0; i < errors.size() && i < MAX_ERRORS_SHOWN; i++) {
            CsvParseException error = errors.get(i);
            text.append("Строка ").append(error.getLineNumber())
                    .append(": ").append(error.getMessage())
                    .append(" [").append(error.getErrorCode()).append("]\n");
        }
        Alerts.warning(text.toString());
    }

    private void saveCsv() {
        if (mirror.size() == 0) {
            Alerts.error("Справочник пуст, нечего сохранять");
            return;
        }
        FileChooser chooser = csvChooser();
        chooser.setInitialFileName("contacts.csv");
        File file = chooser.showSaveDialog(stage);
        if (file == null) {
            return;
        }
        runner.setOnSuccess(() -> statusBar.setStatus("Сохранено в " + file.getName()));
        runner.run(new SaveCsvTask(file.toPath(), mirror.toArray()));
    }

    private FileChooser csvChooser() {
        FileChooser chooser = new FileChooser();
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV", "*.csv"));
        return chooser;
    }

    private void importFile() {
        File file = formatChooser().showOpenDialog(stage);
        if (file == null) {
            return;
        }
        int version;
        try {
            version = Serializer.forFile(file.toPath()).readVersion(file.toPath());
        } catch (Exception error) {
            Alerts.error(error.getMessage());
            return;
        }
        if (!MigrationDialog.ask(version, Serializer.SCHEMA_VERSION)) {
            statusBar.setStatus("Миграция отменена");
            return;
        }
        ContactStore parsed = new ContactStore();
        ImportTask task = new ImportTask(file.toPath(), parsed);
        runner.setOnSuccess(() -> {
            try {
                client.replaceAll(toDtos(parsed.toArray()));
                lastKey = null;
                refresh();
                statusBar.setStatus("Импортировано контактов: " + task.getValue());
            } catch (ApiException error) {
                Alerts.error(error.getMessage());
            }
        });
        runner.run(task);
    }

    private void exportFile() {
        if (mirror.size() == 0) {
            Alerts.error("Справочник пуст, нечего сохранять");
            return;
        }
        Optional<Integer> version = ExportVersionDialog.chooseVersion(Serializer.SUPPORTED_VERSIONS);
        if (version.isEmpty()) {
            return;
        }
        FileChooser chooser = formatChooser();
        chooser.setInitialFileName("contacts");
        File chosen = chooser.showSaveDialog(stage);
        if (chosen == null) {
            return;
        }
        File file = withExtension(chosen, chooser.getSelectedExtensionFilter());
        runner.setOnSuccess(() -> statusBar.setStatus("Экспортировано в " + file.getName() + " (v" + version.get() + ")"));
        runner.run(new ExportTask(file.toPath(), mirror.toArray(), version.get()));
    }

    private File withExtension(File file, FileChooser.ExtensionFilter filter) {
        String name = file.getName().toLowerCase(Locale.ROOT);
        if (name.endsWith(".json") || name.endsWith(".ctb") || filter == null) {
            return file;
        }
        return new File(file.getPath() + filter.getExtensions().get(0).substring(1));
    }

    private FileChooser formatChooser() {
        FileChooser chooser = new FileChooser();
        chooser.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter("JSON", "*.json"),
                new FileChooser.ExtensionFilter("Бинарный файл", "*.ctb"));
        return chooser;
    }

    private void addContact() {
        new ContactDialog(null).showAndWait().ifPresent(contact -> {
            try {
                client.create(ContactDto.from(contact));
                lastKey = contact.getName();
                refresh();
                statusBar.setStatus("Добавлен " + contact.getName());
            } catch (ApiException error) {
                Alerts.error(error.getMessage());
            }
        });
    }

    private void editContact() {
        Contact selected = table.getSelectionModel().getSelectedItem();
        if (!(selected instanceof Editable)) {
            return;
        }
        new ContactDialog((CorporateContact) selected).showAndWait().ifPresent(changed -> {
            try {
                client.update(selected.getName(), ContactDto.from(changed));
                lastKey = changed.getName();
                refresh();
                statusBar.setStatus("Изменён " + changed.getName());
            } catch (ApiException error) {
                Alerts.error(error.getMessage());
            }
        });
    }

    private void deleteContact() {
        Contact selected = table.getSelectionModel().getSelectedItem();
        if (selected == null || !Alerts.confirm("Удалить " + selected.getName() + "?")) {
            return;
        }
        try {
            client.delete(selected.getName());
            lastKey = selected.getName();
            refresh();
            statusBar.setStatus("Удалён " + selected.getName());
        } catch (ApiException error) {
            Alerts.error(error.getMessage());
        }
    }

    private void findContact() {
        String name = searchField.getText().trim();
        if (name.isEmpty()) {
            return;
        }
        try {
            Optional<ContactDto> found = client.findByKey(name);
            if (found.isEmpty()) {
                statusBar.setStatus("Не найден: " + name);
                drawTrie();
                return;
            }
            lastKey = found.get().name();
            statusBar.setStatus("Найден: " + lastKey);
            if (prefixField.getText().isEmpty()) {
                refresh();
            } else {
                prefixField.clear();
            }
        } catch (ApiException error) {
            Alerts.error(error.getMessage());
        }
    }

    private void generate() {
        int count;
        try {
            count = Integer.parseInt(countField.getText().trim());
        } catch (NumberFormatException error) {
            Alerts.error("Количество должно быть целым числом");
            return;
        }
        if (count < 1 || count > MAX_GENERATE) {
            Alerts.error("Количество должно быть от 1 до " + MAX_GENERATE);
            return;
        }
        Task<Integer> task = new Task<>() {
            @Override
            protected Integer call() {
                return client.generate(count);
            }
        };
        runner.setOnSuccess(() -> {
            refresh();
            statusBar.setStatus("Сгенерировано контактов: " + task.getValue());
        });
        runner.run(task);
    }

    private void refresh() {
        if (!refreshInFlight.compareAndSet(false, true)) {
            refreshQueued.set(true);
            return;
        }
        String prefix = prefixField.getText();
        Task<List<ContactDto>> task = new Task<>() {
            @Override
            protected List<ContactDto> call() {
                return client.findAll("", MAX_FETCH);
            }
        };
        task.setOnSucceeded(event -> Platform.runLater(() -> {
            applySnapshot(task.getValue(), prefix);
            refreshInFlight.set(false);
            if (refreshQueued.getAndSet(false)) {
                refresh();
            }
        }));
        task.setOnFailed(event -> Platform.runLater(() -> {
            refreshInFlight.set(false);
            rows.clear();
            statusBar.setStatus("Сервер недоступен");
            if (!serverWarningShown) {
                serverWarningShown = true;
                Throwable cause = task.getException();
                Alerts.error(cause == null ? "Сервер недоступен" : cause.getMessage());
            }
        }));
        network.submit(task);
    }

    private void applySnapshot(List<ContactDto> data, String prefix) {
        serverWarningShown = false;
        ContactStore rebuilt = new ContactStore();
        List<Contact> matches = new ArrayList<>();
        for (ContactDto dto : data) {
            Contact contact = dto.toContact();
            try {
                rebuilt.add(contact);
            } catch (DuplicateKeyException ignored) {
                continue;
            }
            if (startsWith(contact.getName(), prefix)) {
                matches.add(contact);
            }
        }
        mirror = rebuilt;
        rows.setAll(matches);
        foundLabel.setText("Найдено: " + mirror.countByPrefix(prefix));
        statusBar.setSize("Всего контактов: " + mirror.size() + ", узлов в дереве: " + mirror.nodeCount());
        selectLastKey();
        drawTrie();
    }

    private void selectLastKey() {
        if (lastKey == null) {
            return;
        }
        for (Contact contact : rows) {
            if (contact.getName().equals(lastKey)) {
                table.getSelectionModel().select(contact);
                table.scrollTo(contact);
                return;
            }
        }
    }

    private boolean startsWith(String name, String prefix) {
        if (prefix == null || prefix.isEmpty()) {
            return true;
        }
        return name != null && name.toLowerCase(Locale.ROOT).startsWith(prefix.toLowerCase(Locale.ROOT));
    }

    private void drawTrie() {
        String prefix = prefixField.getText();
        triePane.draw(mirror.snapshot(prefix, MAX_TRIE_NODES), prefix, lastKey);
    }

    private List<ContactDto> toDtos(Contact[] contacts) {
        List<ContactDto> dtos = new ArrayList<>(contacts.length);
        for (Contact contact : contacts) {
            dtos.add(ContactDto.from(contact));
        }
        return dtos;
    }
}
