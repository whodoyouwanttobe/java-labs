package org.example.ui;

import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;

public class Alerts {

    public static void error(String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR, message);
        alert.setHeaderText(null);
        alert.showAndWait();
    }

    public static void warning(String message) {
        Alert alert = new Alert(Alert.AlertType.WARNING, message);
        alert.setHeaderText(null);
        alert.showAndWait();
    }

    public static boolean confirm(String message) {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION, message, ButtonType.YES, ButtonType.NO);
        alert.setHeaderText(null);
        return alert.showAndWait().orElse(ButtonType.NO) == ButtonType.YES;
    }

    /**
     * Конфликт версий (HTTP 412): объясняет, что запись изменили, и предлагает осознанную
     * перезапись. Возвращает {@code true}, если пользователь выбрал «Перезаписать».
     */
    public static boolean conflict(String message) {
        ButtonType overwrite = new ButtonType("Перезаписать", ButtonBar.ButtonData.OK_DONE);
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION, message, overwrite, ButtonType.CANCEL);
        alert.setHeaderText("Конфликт версий");
        return alert.showAndWait().orElse(ButtonType.CANCEL) == overwrite;
    }
}

