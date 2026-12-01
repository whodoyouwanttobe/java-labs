# Лабораторная работа 5. Spring Boot: сервер, REST API

Вариант 4: справочник контактов, префиксное дерево (Trie) по имени.

ЛР5 продолжает ЛР4: предметная логика вынесена в серверное приложение на Spring Boot,
появился REST API; **GUI работает в том же процессе и обращается к сервису напрямую, минуя HTTP**
(методичка, раздел ЛР5).

## Запуск

```bash
mvn test                                        # тесты (58 из ЛР4 + свои)
mvn javafx:run                                  # окно + сервер на 8080
mvn exec:java -Dexec.mainClass=org.example.server.ServerApp   # только сервер
```

## Проверка ручек

```bash
curl http://localhost:8080/api/contacts
curl "http://localhost:8080/api/contacts?prefix=Иван&limit=10"
curl "http://localhost:8080/api/contacts/Иванов%20Иван"

curl -X POST http://localhost:8080/api/contacts \
     -H "Content-Type: application/json" \
     -d '{"type":"corporate","name":"Тестов Тест","phone":"+79000000000","email":"t@t.ru","organization":"НГТУ","position":"Инженер","internalNumber":"123"}' -i
```

После `POST` строка появляется в таблице сама — это «максимум» из оценочной таблицы.

## Что добавлено в ЛР5

| Где | Что | Чья зона |
|---|---|---|
| `server/ServerApp` | `@SpringBootApplication`, `main` для автономного запуска сервера | бэкенд |
| `server/config/StoreConfig` | `ContactStore` как singleton-бин (`@Bean`) | бэкенд |
| `server/ContactService` | `@Service`: те же методы, что у хранилища, плюс `replaceAll` и `addChangeListener` | бэкенд |
| `server/ContactController` | `GET /api/contacts`, `GET /api/contacts/{name}`, `POST /api/contacts` (201 + `Location`) | бэкенд |
| `ui/MainApp` | `init()` поднимает контекст, `start()` берёт бины, `stop()` закрывает контекст; кнопка «Обновить»; автообновление по слушателю | **фронтенд** |

`ContactService` повторяет API `ContactStore`, поэтому в `MainApp` менялось только имя получателя вызова,
а `ContactTable`, `TriePane` и диалоги не тронуты.

Изменения сборки: убран `module-info.java` (Spring Boot и JPMS не дружат), `mainClass` → `org.example.Main`,
добавлены Spring BOM и `spring-boot-starter-web`, у компилятора включён `-parameters`.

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
