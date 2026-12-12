# Лабораторная работа 3. Сериализация, десериализация и тестирование

Вариант 4: справочник контактов, префиксное дерево (Trie) по имени.

ЛР3 — это ЛР2 плюс сохранение справочника в JSON (Jackson) и в бинарный файл через `Serializable`. Дерево, хранилище,
CSV и окно описаны в `../lab2/README.md`.

## Запуск

Папку `lab3` открыть в VS Code с расширением Extension Pack for Java. Нужен JDK 21 или новее.

- окно: Run and Debug, конфигурация «Окно» (или `mvn javafx:run`);
- сравнение форматов для отчёта: конфигурация «FormatComparison»;
- тесты: панель Testing, Run Tests (или `mvn test`).

## Что добавлено

| Где | Что |
|---|---|
| `io/Serializer` | общий интерфейс: `getFormat()`, `save(...)`, `load(...)`, константа `SCHEMA_VERSION` |
| `io/JsonSerializer` | JSON через Jackson; переводит `Contact` в `ContactDto` и обратно |
| `io/BinarySerializer` | бинарный файл `.ctb`: `writeInt(версия)` + `writeObject(contacts)` |
| `io/dto/ContactDto`, `ContactFileDto` | простые классы с полями — то, что лежит в JSON |
| `io/SerializationException` | ошибка чтения файла с понятным текстом |
| `model/Contact` и наследники | `implements Serializable`, `serialVersionUID = 1L` |
| `tasks/ExportTask`, `ImportTask` | экспорт и импорт в фоне |
| `ui/MainApp`, `StatusBarView`, `TaskRunner` | кнопки «Импорт» и «Экспорт», панель состояния, запуск фоновых задач |
| `demo/FormatComparison` | размер и среднее время записи/чтения за 5 прогонов на 10 000 контактах |

Jackson подключён в `pom.xml`. В `module-info.java`: `requires com.fasterxml.jackson.databind` и
`opens org.example.io.dto` — Jackson заполняет поля DTO через рефлексию.

Формат выбирается по расширению файла (`Serializer.forFile`). Импорт идёт в новое хранилище, старое
заменяется только если файл прочитан без ошибок.

## JSON

```json
{
  "schema_version" : 1,
  "contacts" : [ {
    "type" : "Corporate",
    "name" : "Игорь Лесной",
    "phone" : "+79130000003",
    "email" : "les@corp.local",
    "organization" : "ООО Альфа",
    "position" : "Инженер",
    "internalNumber" : "204"
  } ]
}
```

`type` — `Contact`, `Emergency` или `Corporate` (как `getType()`), по нему создаётся нужный класс.
У некорпоративных контактов `position` и `internalNumber` равны `null`.

## Бинарный формат `.ctb` (Serializable)

`Contact` и наследники реализуют `Serializable`. `ObjectOutputStream` пишет сначала
`writeInt(SCHEMA_VERSION)`, потом весь массив `Contact[]` одним `writeObject`. Чтение — в том же
порядке через `ObjectInputStream`.

- `SCHEMA_VERSION` — версия формата файла, такая же, как `schema_version` в JSON.
- `serialVersionUID` — версия класса. Не совпала с файлом → `InvalidClassException`.

## Ошибки

Любая проблема с содержимым файла — `SerializationException` с понятным текстом, его показывает окно:

| Что с файлом | Откуда берётся |
|---|---|
| пустой или обрывается | `EOFException` |
| не наш файл, битые байты, другой `serialVersionUID` | `ObjectStreamException`, `ClassNotFoundException`, `ClassCastException` |
| битый JSON, лишние или неверные поля | `JsonProcessingException` |
| версия схемы не 1 | своя проверка |
| нет имени, нет типа, неизвестный тип, буквы во внутреннем номере | своя проверка в `JsonSerializer.fromDto` |
| два контакта с одним именем | `DuplicateKeyException` из хранилища, в `ImportTask` |

Чего нет (задание не требует): фильтра классов `ObjectInputFilter` при чтении чужих файлов и проверки
полей после `readObject`.

## Тесты

- `SerializerTest` — сохранение и загрузка дают те же контакты (оба формата), выбор формата по расширению;
- `FixtureTest` — готовые файлы из `src/test/resources/fixtures`: правильные и испорченные;
- тесты из ЛР2 (дерево, хранилище, CSV, генератор).
