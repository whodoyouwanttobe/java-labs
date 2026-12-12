# Лабораторная работа 1. Разработка модели данных

Вариант 4: справочник контактов.

## Запуск

Папку `lab1` открыть в VS Code с расширением Extension Pack for Java. Нужен JDK 21 или новее.

- окно: Run and Debug, конфигурация «Окно» (или `mvn javafx:run`);
- тесты: панель Testing, Run Tests (или `mvn test`).

## Структура

| Пакет | Классы | Назначение |
|---|---|---|
| `model` | `Contact`, `EmergencyContact`, `CorporateContact`, `Editable` | иерархия контактов и интерфейс проверки |
| `csv` | `CsvLoader`, `CsvSaver`, `CsvParseException`, `CsvErrorCode` | чтение и запись CSV, пропуск битых строк |
| `ui` | `MainApp`, `ContactTable`, `ContactDialog`, `Alerts` | окно, таблица, диалог добавления и изменения |

