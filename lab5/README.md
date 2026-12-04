# Лабораторная работа 5. Spring Boot: сервер, REST API

Вариант 4: справочник контактов, префиксное дерево (Trie) по имени.

ЛР5 продолжает ЛР4: предметная логика вынесена в серверное приложение на Spring Boot,
появился REST API; **GUI работает в том же процессе и обращается к сервису напрямую, минуя HTTP**
(методичка, раздел ЛР5).

Нужен **JDK 21** (Spring Boot 3.3 официально поддерживает 17–22).

## Запуск

```bash
mvn test                                                      # 77 тестов
mvn javafx:run                                                # окно + сервер на 127.0.0.1:8080
mvn exec:java -Dexec.mainClass=org.example.server.ServerApp    # только сервер
```

## REST API

| Метод | Путь | Тело / параметры | Ответ | Коды |
|---|---|---|---|---|
| `GET` | `/api/contacts` | `prefix`, `type` (`contact`/`corporate`/`emergency`), `limit` | массив контактов | 200, 400 |
| `GET` | `/api/contacts/search` | `prefix`, `type`, `limit` | массив (автодополнение) | 200, 400 |
| `GET` | `/api/contacts/{name}` | — | контакт | 200, 404 |
| `POST` | `/api/contacts` | `{type,name,phone,email,organization,position,internalNumber}` | контакт | 201 + `Location`, 400, 409 |
| `PUT` | `/api/contacts/{name}` | тот же JSON | контакт | 200, 400, 404, 409, 422 |
| `DELETE` | `/api/contacts/{name}` | — | — | 204, 404 |
| `PUT` | `/api/contacts` | массив контактов | `{"count":N}` | 200, 400, 409 |
| `POST` | `/api/contacts/generate?count=N` | — | `{"count":N}` | 200 |
| `POST` | `/api/export?format=json\|bin&version=1..3` | — | файл + `Content-Disposition` | 200, 400 |
| `POST` | `/api/import?format=json\|bin` | тело — файл целиком | `{"count":N}` | 200, 400, 409, 422 |

Ответ с контактом:

```json
{"type":"Corporate","name":"Тестов Тест","phone":"+79000000000","email":"t@t.ru",
 "organization":"НГТУ","position":"Инженер","internalNumber":"123",
 "updatedAt":"2026-12-05","note":""}
```

`position` и `internalNumber` есть только у корпоративного контакта. В запросе `type` — строчными
(`contact`/`corporate`/`emergency`), в ответе — с большой буквы (`Contact`/`Corporate`/`Emergency`).
`version` у экспорта необязателен, по умолчанию — текущая схема (3).
Импорт **заменяет** справочник целиком и применяет миграции ЛР4 (файл v1/v2 читается как v3).

## Ошибки — RFC 9457 (`ProblemDetail`)

```json
{"type":"about:blank","title":"Контакт уже существует","status":409,
 "detail":"Контакт с именем \"Тест\" уже есть","instance":"/api/contacts"}
```

| Код | Когда |
|---|---|
| 400 | нет `name`, неизвестный `type`, неизвестный `format`, битый файл, пустое тело импорта |
| 404 | нет контакта по имени |
| 409 | дубликат имени |
| 422 | `PUT` не-`Editable` контакта (и по существующей записи, и по телу запроса), импорт файла новее схемы (`VERSION_TOO_NEW`) |

Коды ошибок чтения файла — `io/SerializationError` (`BAD_FORMAT`, `VERSION_TOO_NEW`, `MISSING_FIELD`, …),
они маппятся в HTTP в `server/error/ApiExceptionHandler`.

## Проверка ручек

```bash
B=http://localhost:8080/api/contacts

curl -s -o /dev/null -w "%{http_code}\n" "$B"                        # 200
curl -s -o /dev/null -w "%{http_code}\n" "$B?limit=-1"               # 200, пустой массив
curl -s -o /dev/null -w "%{http_code}\n" "$B/search?prefix=Ив"       # 200
curl -s "$B?type=corporate"                                          # только корпоративные

curl -s -X POST "$B" -H 'Content-Type: application/json' \
  -d '{"type":"corporate","name":"Тест","phone":"+7900","organization":"НГТУ","position":"инженер","internalNumber":"1"}' -i | head -1
                                                                     # 201 + Location
curl -s -o /dev/null -w "%{http_code}\n" -X POST "$B" \
  -H 'Content-Type: application/json' -d '{"type":"contact","phone":"+7900"}'       # 400
curl -s -o /dev/null -w "%{http_code}\n" -X POST "$B" \
  -H 'Content-Type: application/json' -d '{"type":"corporate","name":"Тест"}'       # 409
curl -s -o /dev/null -w "%{http_code}\n" -X PUT "$B/Тест" \
  -H 'Content-Type: application/json' -d '{"type":"contact","name":"Тест"}'         # 422
curl -s -o /dev/null -w "%{http_code}\n" -X DELETE "$B/Тест"          # 204
curl -s -o /dev/null -w "%{http_code}\n" "$B/Нет"                     # 404 + ProblemDetail

# экспорт/импорт через сеть
curl -s -X POST "$B/../export?format=json&version=2" -o contacts-v2.json -D -
curl -s -X POST "$B/../import" -H 'Content-Type: application/octet-stream' --data-binary @contacts-v2.json
                                                                     # {"count":N}
```

После `POST` строка появляется в таблице сама — это «максимум» из оценочной таблицы.

## Тесты

`mvn test` — 77 тестов: 60 из ЛР3/ЛР4 (структура, сериализация, миграции, фильтр десериализации)
и 17 на REST API (`server/ContactApiTest`, MockMvc): список, создание, дубликат, `PUT` редактируемого
и нередактируемого, 404 с телом, `DELETE`, поиск по префиксу, фильтр по типу, `limit=-1`, экспорт
JSON/бинарь, импорт битого файла, импорт файла из будущего, импорт старого файла с миграцией.

В тестах Mockito переключён на `mock-maker-subclass` (`src/test/resources/mockito-extensions`):
inline-агент не может прицепиться к JVM в ограниченном окружении, а моки в тестах не используются.

## Что добавлено в ЛР5

| Где | Что | Чья зона |
|---|---|---|
| `server/ServerApp` | `@SpringBootApplication`, `main` для автономного запуска сервера | бэкенд |
| `server/config/StoreConfig` | `ContactStore` как singleton-бин (`@Bean`) | бэкенд |
| `server/ContactService` | `@Service`: мутации, выборка с фильтрами, `generate`, `export`/`import`, `addChangeListener` | бэкенд |
| `server/ContactController` | CRUD, `/search`, `type`-фильтр, `replaceAll`, `/generate` | бэкенд |
| `server/DataTransferController` | `POST /api/export`, `POST /api/import` (сериализация ЛР3 как сервис) | бэкенд |
| `server/error/ApiExceptionHandler` | единый формат `ProblemDetail` для 400/404/409/422 | бэкенд |
| `server/RequestSizeFilter` | 413, если тело больше 32 МБ | бэкенд |
| `io/SerializationError`, `SerializationException.code()` | коды ошибок чтения, включая `VERSION_TOO_NEW` | бэкенд |
| `store/ContactStore` | `clear()`, `addAll()`, атомарный `replaceAll()`, `KeyNotFoundException` в `update` | бэкенд |
| `ui/MainApp` | `init()` поднимает контекст, `start()` берёт бины, `stop()` закрывает контекст; кнопка «Обновить»; автообновление по слушателю | **фронтенд** |

`ContactService` повторяет API `ContactStore`, поэтому в `MainApp` менялось только имя получателя вызова,
а `ContactTable`, `TriePane` и диалоги не тронуты.

Изменения сборки: убран `module-info.java` (Spring Boot и JPMS не дружат), `mainClass` → `org.example.Main`,
добавлены Spring BOM и `spring-boot-starter-web`, у компилятора включён `-parameters`
(иначе Spring 6 не находит имена аргументов `@RequestParam`).

## Версии схемы (`SCHEMA_VERSION = 3`, из ЛР4)

| Версия | Поля контакта | Что нового |
|---|---|---|
| 1 | `type`, `name`, `phone`, `email`, `organization` (+ `position`, `internalNumber` у `Corporate`) | исходный формат из ЛР3 |
| 2 | поля v1 + `updatedAt` | дата изменения (по умолчанию `"1970-01-01"`, не `null`) |
| 3 | поля v2 + `note` | заметка (по умолчанию `""`, не `null`) |

## Из ЛР4 (без изменений)

| Где | Что |
|---|---|
| `model/Contact` | поля `updatedAt`, `note`, значения по умолчанию, кастомные `writeObject`/`readObject` с версией |
| `io/ContactMigrator` | шаги `migrateV1ToV2`, `migrateV2ToV3`, цепочка `migrate(ContactFileDto)` |
| `io/Serializer` | `SCHEMA_VERSION = 3`, `readVersion(file)`, `save(contacts, file, version)`, `SUPPORTED_VERSIONS` |
| `ui/MigrationDialog` | «Файл версии X. Мигрировать до 3?» перед импортом старого файла |
| `ui/ExportVersionDialog` | выбор версии при экспорте с предупреждением о потере полей |
| `ui/StatusBarView`, `ui/TaskRunner` | нижняя панель состояния и запуск фоновых задач |
