package org.example.ui;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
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
import org.example.client.ContactEventDto;
import org.example.client.EventSubscription;
import org.example.client.HttpApiClient;
import org.example.csv.CsvParseException;
import org.example.io.Serializer;
import org.example.model.Contact;
import org.example.model.CorporateContact;
import org.example.model.Editable;
import org.example.store.ContactStore;
import org.example.store.DuplicateKeyException;
import org.example.tasks.LoadCsvTask;
import org.example.tasks.SaveCsvTask;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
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
    private static final int MAX_HISTORY = 200;

    private final ApiClient client = new HttpApiClient(System.getProperty("api.url", "http://localhost:8080"));
    private final ExecutorService network = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "api-client");
        thread.setDaemon(true);
        return thread;
    });
    private final AtomicBoolean refreshInFlight = new AtomicBoolean();
    private final AtomicBoolean refreshQueued = new AtomicBoolean();
    private final ObservableList<Contact> rows = FXCollections.observableArrayList();
    private final ObservableList<ContactEventDto> historyRows = FXCollections.observableArrayList();
    private ContactStore mirror = new ContactStore();
    private boolean serverWarningShown;
    private String lastKey;
    private EventSubscription subscription;

    private Stage stage;
    private final ContactTable table = new ContactTable(rows);
    private final TriePane triePane = new TriePane();
    private final EventTable historyTable = new EventTable(historyRows);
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
        if (subscription != null) {
            subscription.close();
        }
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

        SplitPane right = new SplitPane(triePane, historyTable);
        right.setOrientation(Orientation.VERTICAL);
        right.setDividerPositions(0.6);

        SplitPane center = new SplitPane(table, right);
        center.setDividerPositions(0.55);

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
        startEvents();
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

    /**
     * Импорт через сеть: клиент не разбирает файл, а отправляет его байты на сервер.
     * Версию и миграции определяет сервер, ответ — сколько записей загружено.
     */
    private void importFile() {
        File file = formatChooser().showOpenDialog(stage);
        if (file == null) {
            return;
        }
        Task<Integer> task = new Task<>() {
            @Override
            protected Integer call() throws Exception {
                updateMessage("Импорт через сервер");
                return client.importFile(Files.readAllBytes(file.toPath()), null);
            }
        };
        runner.setOnSuccess(() -> {
            lastKey = null;
            refresh();
            statusBar.setStatus("Импортировано контактов: " + task.getValue());
        });
        runner.run(task);
    }

    /** Экспорт через сеть: файл сериализует сервер, клиент только сохраняет полученные байты. */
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
        String format = formatOf(file);
        int schemaVersion = version.get();
        Task<Void> task = new Task<>() {
            @Override
            protected Void call() throws Exception {
                updateMessage("Экспорт через сервер");
                Files.write(file.toPath(), client.export(format, schemaVersion));
                return null;
            }
        };
        runner.setOnSuccess(() -> statusBar.setStatus(
                "Экспортировано с сервера в " + file.getName() + " (v" + schemaVersion + ")"));
        runner.run(task);
    }

    private static String formatOf(File file) {
        return file.getName().toLowerCase(Locale.ROOT).endsWith(".ctb") ? "bin" : "json";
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

    /**
     * Изменение с оптимистичной блокировкой: перед сохранением берём актуальный ETag,
     * чтобы сервер мог отклонить запись, если её успел изменить кто-то другой.
     */
    private void editContact() {
        Contact selected = table.getSelectionModel().getSelectedItem();
        if (!(selected instanceof Editable)) {
            return;
        }
        new ContactDialog((CorporateContact) selected).showAndWait().ifPresent(changed -> {
            try {
                String etag = client.findVersioned(selected.getName())
                        .map(ApiClient.VersionedContact::etag)
                        .orElse(null);
                client.update(selected.getName(), ContactDto.from(changed), etag);
                lastKey = changed.getName();
                refresh();
                statusBar.setStatus("Изменён " + changed.getName());
            } catch (ApiException error) {
                if (error.isConflict()) {
                    resolveConflict(selected.getName(), changed, error);
                } else {
                    Alerts.error(error.getMessage());
                }
            }
        });
    }

    /** 412: показываем, что запись изменили, и перезаписываем только по явному согласию. */
    private void resolveConflict(String name, Contact changed, ApiException error) {
        ContactDto server = error.getCurrent();
        String actual = server == null ? ""
                : "\nНа сервере: " + server.phone() + ", " + server.email()
                + (server.updatedAt() == null ? "" : ", изменён " + server.updatedAt());
        boolean overwrite = Alerts.conflict("Контакт '" + name + "' изменён другим клиентом." + actual
                + "\n\nПерезаписать его вашей версией?");
        if (!overwrite) {
            refresh();
            return;
        }
        try {
            // "*" — осознанная перезапись: сервер разрешает её, даже если ETag уже другой.
            client.update(name, ContactDto.from(changed), "*");
            lastKey = changed.getName();
            refresh();
            statusBar.setStatus("Перезаписано поверх изменений сервера: " + name);
        } catch (ApiException retry) {
            Alerts.error(retry.getMessage());
        }
    }

    /**
     * Подписка на SSE: сервер сам присылает изменения, опрос по таймеру больше не нужен.
     * История подгружается отдельно, чтобы панель не пустовала до первого события.
     */
    private void startEvents() {
        try {
            long revision = client.revision();
            loadHistory(revision);
            subscription = client.subscribeEvents(revision,
                    event -> Platform.runLater(() -> addEvent(event)),
                    () -> Platform.runLater(this::refresh),
                    error -> Platform.runLater(() ->
                            statusBar.setStatus("Поток событий: " + error.getMessage())));
        } catch (ApiException error) {
            statusBar.setStatus("Поток событий недоступен: " + error.getMessage());
        }
    }

    private void loadHistory(long revision) {
        network.submit(() -> {
            try {
                List<ContactEventDto> events = new ArrayList<>(client.history(Math.max(0, revision - MAX_HISTORY)));
                Collections.reverse(events);
                Platform.runLater(() -> historyRows.setAll(events));
            } catch (ApiException ignored) {
                // история не критична: подписка всё равно покажет новые события
            }
        });
    }

    private void addEvent(ContactEventDto event) {
        historyRows.add(0, event);
        if (historyRows.size() > MAX_HISTORY) {
            historyRows.remove(MAX_HISTORY, historyRows.size());
        }
        refresh();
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
        Task<Snapshot> task = new Task<>() {
            @Override
            protected Snapshot call() {
                // полный снимок нужен для дерева и счётчиков
                List<ContactDto> all = client.findAll("", MAX_FETCH);
                // автодополнение по префиксу — операция варианта, выполняется на сервере
                List<ContactDto> byPrefix = prefix == null || prefix.isBlank()
                        ? all
                        : client.findAll(prefix, MAX_FETCH);
                return new Snapshot(all, byPrefix);
            }
        };
        task.setOnSucceeded(event -> Platform.runLater(() -> {
            applySnapshot(task.getValue());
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

    /** Снимок с сервера: полный список для дерева и выборка по префиксу для таблицы. */
    private record Snapshot(List<ContactDto> all, List<ContactDto> byPrefix) {
    }

    private void applySnapshot(Snapshot snapshot) {
        serverWarningShown = false;
        ContactStore rebuilt = new ContactStore();
        for (ContactDto dto : snapshot.all()) {
            try {
                rebuilt.add(dto.toContact());
            } catch (DuplicateKeyException ignored) {
                continue;
            }
        }
        List<Contact> matches = new ArrayList<>(snapshot.byPrefix().size());
        for (ContactDto dto : snapshot.byPrefix()) {
            matches.add(dto.toContact());
        }
        mirror = rebuilt;
        rows.setAll(matches);
        foundLabel.setText("Найдено: " + matches.size());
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
