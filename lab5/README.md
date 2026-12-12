# Лабораторная работа 5. Spring Boot: сервер, REST API

Вариант 4: справочник контактов, префиксное дерево (Trie) по имени.

ЛР5 продолжает ЛР4: предметная логика вынесена в серверное приложение на Spring Boot,
появился REST API; **GUI работает в том же процессе и обращается к сервису напрямую, минуя HTTP**
(методичка, раздел ЛР5).

Нужен **JDK 21** (Spring Boot 3.3 официально поддерживает 17–22).

## Запуск

```bash
mvn test                                                      # 89 тестов
mvn javafx:run                                                # окно + сервер на 127.0.0.1:8080
mvn exec:java -Dexec.mainClass=org.example.server.ServerApp    # только сервер
```

## REST API

| Метод | Путь | Тело / параметры | Ответ | Коды |
|---|---|---|---|---|
| `GET` | `/api/contacts` | `prefix`, `type` (`contact`/`corporate`/`emergency`), `organization`, `limit` | массив контактов | 200, 400 |
| `GET` | `/api/contacts/search` | `prefix`, `type`, `organization`, `limit` | массив (автодополнение) | 200, 400 |
| `GET` | `/api/contacts/count` | `prefix` | `{"count":N}` — размер поддерева | 200 |
| `GET` | `/api/contacts/{name}` | `If-None-Match` (необязательно) | контакт + `ETag`; 304 при совпадении | 200, 304, 404 |
| `POST` | `/api/contacts` | `{type,name,phone,email,organization,position,internalNumber}` | контакт + `ETag` | 201 + `Location`, 400, 409 |
| `PUT` | `/api/contacts/{name}` | тот же JSON + `If-Match` (необязательно) | контакт + новый `ETag` | 200, 400, 404, 409, 412, 422 |
| `DELETE` | `/api/contacts/{name}` | `If-Match` (необязательно) | — | 204, 404, 412 |
| `PUT` | `/api/contacts` | массив контактов | `{"count":N}` | 200, 400, 409 |
| `POST` | `/api/contacts/generate?count=N` | — | `{"count":N}` | 200 |
| `POST` | `/api/export?format=json\|bin&version=1..3` | — | файл + `Content-Disposition` | 200, 400 |
| `POST` | `/api/import?format=json\|bin` | тело — файл целиком | `{"count":N}` | 200, 400, 409, 422 |
| `GET` | `/api/events` | `Accept: text/event-stream`, `Last-Event-ID` | поток SSE: `id`, `event`, `data` | 200 |
| `GET` | `/api/events/history?since=` | — | массив событий журнала | 200 |
| `GET` | `/api/events/revision` | — | `{"revision":N}` | 200 |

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
| 412 | устаревший `If-Match`: запись уже изменена другим клиентом (в теле — `current`) |
| 422 | `PUT` не-`Editable` контакта (и по существующей записи, и по телу запроса), импорт файла новее схемы (`VERSION_TOO_NEW`) |

Коды ошибок чтения файла — `io/SerializationError` (`BAD_FORMAT`, `VERSION_TOO_NEW`, `MISSING_FIELD`, …),
они маппятся в HTTP в `server/error/ApiExceptionHandler`.

`POST /api/store/swap?structure=…` не реализован осознанно: по варианту структура одна (Trie по имени),
методичка разрешает пропустить ручку, если реализаций несколько нет.

## Живые события и ETag (надстройка «максимум»)

**SSE.** `GET /api/events` держит соединение открытым и присылает каждую мутацию:

```bash
curl -N -H 'Accept: text/event-stream' http://127.0.0.1:8080/api/events
# :connected
# id:3
# event:created
# data:{"id":3,"at":"2026-12-12T03:48:45Z","kind":"CREATED","name":"Поток","affected":1}
# :ping        каждые 15 секунд, чтобы прокси не закрыли «молчащее» соединение
```

Ревизия монотонна, журнал хранит последние 1000 событий. При обрыве клиент переподключается
с `Last-Event-ID: N` и получает пропущенное; `GET /api/events/history?since=N` — тот же журнал
обычным JSON (панель истории и клиенты без SSE).

Рассылка и подписка идут под общим замком: при очень медленном клиенте мутация подождёт. Для одного-двух
клиентов это проще и предсказуемее, чем отдельная очередь на каждого подписчика; в отчёте это
осознанный компромисс, а не недосмотр.

**ETag/If-Match.** `ETag` — SHA-256 от канонического JSON контакта, поэтому меняется от любого поля.
`PUT`/`DELETE` с устаревшим `If-Match` дают `412` и актуальную запись в `current`;
`If-Match: *` — осознанная перезапись. `If-None-Match` на `GET` даёт `304`.

```bash
ETAG=$(curl -s -D - -o /dev/null http://127.0.0.1:8080/api/contacts/Тест \
       | grep -i '^etag:' | cut -d' ' -f2 | tr -d '\r')
curl -s -o /dev/null -w '%{http_code}\n' -X PUT http://127.0.0.1:8080/api/contacts/Тест \
  -H 'Content-Type: application/json' -H "If-Match: $ETAG" -d '{...}'     # 200
curl -s -o /dev/null -w '%{http_code}\n' -X PUT http://127.0.0.1:8080/api/contacts/Тест \
  -H 'Content-Type: application/json' -H 'If-Match: "stale"' -d '{...}'   # 412
```

## Проверка ручек

```bash
B=http://localhost:8080/api/contacts

curl -s -o /dev/null -w "%{http_code}\n" "$B"                        # 200
curl -s -o /dev/null -w "%{http_code}\n" "$B?limit=-1"               # 200, пустой массив
curl -s -o /dev/null -w "%{http_code}\n" "$B/search?prefix=Ив"       # 200
curl -s "$B?type=corporate"                                          # только корпоративные
curl -s "$B?organization=нгту"                                       # фильтр по организации
curl -s "$B/count?prefix=Ив"                                         # {"count":N}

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

`mvn test` — 89 тестов: 60 из ЛР3/ЛР4 (структура, сериализация, миграции, фильтр десериализации),
26 на REST API (`server/ContactApiTest`, MockMvc) и 3 на SSE (`server/EventStreamTest`, реальный порт).

`ContactApiTest`: список, создание, дубликат, `PUT` редактируемого и нередактируемого, 404 с телом,
`DELETE`, поиск по префиксу, фильтры по типу и организации, подсчёт в поддереве, `limit=-1`,
экспорт JSON/бинарь, импорт битого файла, импорт файла из будущего, импорт старого файла с миграцией,
`ETag`/`304`, `If-Match` свежий и устаревший (`412` + `current`), `*`-перезапись, `412` на `DELETE`,
журнал `history` и `revision`.

`EventStreamTest` поднимает сервер на случайном порту и проверяет, что подписчик получает `event:created`
с телом созданного контакта, что `Last-Event-ID` догоняет пропущенные события и что пустой журнал
отдаёт `[]`.

В тестах Mockito переключён на `mock-maker-subclass` (`src/test/resources/mockito-extensions`):
inline-агент не может прицепиться к JVM в ограниченном окружении, а моки в тестах не используются.

## Что добавлено в ЛР5

| Где | Что | Чья зона |
|---|---|---|
| `server/ServerApp` | `@SpringBootApplication`, `main` для автономного запуска сервера | бэкенд |
| `server/config/StoreConfig` | `ContactStore` как singleton-бин (`@Bean`) | бэкенд |
| `server/ContactService` | `@Service`: мутации, выборка с фильтрами, `generate`, `export`/`import`, `addChangeListener`, журнал ревизий | бэкенд |
| `server/event/EventLog` | кольцевой журнал на 1000 событий, монотонная ревизия |
| `server/event/EventController` | SSE `/api/events` (heartbeat 15 с, `Last-Event-ID`), `/history`, `/revision` |
| `server/Etag` | сильный ETag = SHA-256 канонического JSON контакта |
| `server/error/PreconditionFailedException` | 412 с актуальным состоянием записи в `current` |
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
