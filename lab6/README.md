# Лабораторная работа № 6 — REST-клиент

Клиент отделён от сервера: окно JavaFX больше не вызывает `ContactService` напрямую,
а ходит в REST API по HTTP (`java.net.http.HttpClient`). Сервер — модуль `lab5`.

## Как запустить

1. Поднять сервер (порт 8080):

   ```
   cd lab5
   mvn exec:java -Dexec.mainClass=org.example.server.ServerApp
   ```

2. Запустить клиент:

   ```
   cd lab6
   mvn javafx:run
   ```

Другой адрес сервера задаётся системным свойством JVM `api.url`:

```
JAVA_TOOL_OPTIONS=-Dapi.url=http://192.168.0.10:8080 mvn javafx:run
```

## Слои

| Слой | Класс | Ответственность |
|---|---|---|
| GUI | `ui.MainApp` | кнопки, таблица, дерево; о сети знает только через `ApiClient` |
| Контракт | `client.ApiClient` | `findAll`, `findByKey`, `create`, `update`, `delete`, `replaceAll`, `generate` |
| Транспорт | `client.HttpApiClient` | `HttpClient`, JSON через Jackson, коды ответов, таймауты |
| Данные | `client.ContactDto` | record — формат сетевого ответа, `toContact()` / `from(Contact)` |
| Ошибки | `client.ApiException` | `status` (0 = сеть недоступна) + текст из `ProblemDetail` |

## Как клиент изображает структуру

Сервер отдаёт полный список (`GET /api/contacts?limit=100000`). Клиент строит из него
локальное отражение — `ContactStore`, по нему и рисуется префиксное дерево на Canvas.
Отражение только для показа: любая правка уходит на сервер, после чего приходит новый снимок.

## Используемые ручки

| Метод | Путь | Код |
|---|---|---|
| GET | `/api/contacts?prefix=&limit=` | 200 |
| GET | `/api/contacts/{name}` | 200 / 404 |
| POST | `/api/contacts` | 201 + `Location` |
| PUT | `/api/contacts/{name}` | 200 / 404 / 409 / 422 |
| DELETE | `/api/contacts/{name}` | 204 / 404 |
| PUT | `/api/contacts` (массив) | 200 `{"count":N}` — замена всего справочника |
| POST | `/api/contacts/generate?count=` | 200 `{"count":N}` |

Ошибки приходят в формате RFC 9457 (`ProblemDetail`): `title`, `status`, `detail`.

## Обработка сетевых ошибок (оценка «максимум»)

- таймаут соединения 2 с, запроса — 10 с;
- `IOException` → `ApiException` с `status = 0`, текст «Сервер недоступен: …»;
- `4xx/5xx` → `ApiException` с кодом и `detail` из тела ответа;
- `GET /{name}` с 404 не считается ошибкой — возвращается `Optional.empty()`;
- `refresh()` не блокирует интерфейс: запрос идёт в отдельном потоке, результат
  применяется в потоке JavaFX, повторные вызовы во время запроса схлопываются в один;
- при недоступном сервере окно остаётся живым, таблица очищается, ошибка показывается один раз.

## Тесты

```
cd lab6
mvn test
```

`HttpApiClientTest` поднимает локальный `com.sun.net.httpserver.HttpServer` и проверяет:
разбор списка, 404 → `Optional.empty()`, тело POST, 409 → код и `detail`, `DELETE` 204,
`PUT` массива, недоступный сервер → `isNetworkError()`.
