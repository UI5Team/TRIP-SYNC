package com.tripsync.ui;

import java.time.LocalDate;
import java.util.Locale;

import org.kordamp.ikonli.Ikon;
import org.kordamp.ikonli.javafx.FontIcon;
import org.kordamp.ikonli.weathericons.WeatherIcons;

import com.tripsync.data.WeatherService;
import com.tripsync.data.WeatherService.Forecast;

import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;

/**
 * 여행 상세의 날짜 옆에 붙는 날씨 표시. 아이콘은 Ikonli 의 Weather Icons 글꼴, 값은 WeatherService(Open-Meteo).
 */
public class WeatherChip extends HBox {

    private final FontIcon icon = new FontIcon(WeatherIcons.REFRESH);
    private final Label text = new Label();
    private final Tooltip tooltip = new Tooltip();

    public WeatherChip() {
        getStyleClass().add("weather-chip");
        setAlignment(Pos.CENTER_LEFT);
        setSpacing(6);
        icon.getStyleClass().add("weather-icon");
        text.getStyleClass().add("weather-text");
        Tooltip.install(this, tooltip);
        getChildren().addAll(icon, text);
        hide();
    }

    public void hide() {
        setVisible(false);
        setManaged(false);
    }

    public void showLoading() {
        show(WeatherIcons.REFRESH, "날씨…", "날씨를 불러오는 중입니다.", true);
    }

    public void showForecast(Forecast forecast, String placeName) {
        String rain = forecast.rainChance() != null && forecast.rainChance() >= 30
                ? " · 비 " + forecast.rainChance() + "%" : "";
        String summary = String.format(Locale.ROOT, "%s %d° / %d°%s", forecast.description(),
                Math.round(forecast.maxC()), Math.round(forecast.minC()), rain);
        String detail = forecast.date() + " " + placeName + " 기준\n" + forecast.description()
                + String.format(Locale.ROOT, ", 최고 %.0f°C · 최저 %.0f°C", forecast.maxC(), forecast.minC())
                + (forecast.rainChance() == null ? "" : ", 비 올 확률 " + forecast.rainChance() + "%")
                + "\n" + WeatherService.ATTRIBUTION;
        show(iconFor(forecast.code()), summary, detail, false);
    }

    /** 예보 범위 밖(16일보다 먼 날 · 지난 날) */
    public void showOutOfRange(LocalDate date) {
        boolean past = date.isBefore(LocalDate.now());
        show(WeatherIcons.TIME_3, past ? "지난 날" : "예보 전",
                (past ? "지난 날짜의 날씨는 보여 주지 않습니다." : "날씨 예보는 여행 16일 전부터 볼 수 있습니다.")
                        + "\n" + WeatherService.ATTRIBUTION, true);
    }

    public void showError(String message) {
        show(WeatherIcons.CLOUD, "날씨 없음", message + "\n" + WeatherService.ATTRIBUTION, true);
    }

    /** 실제 예보를 보여 주는 중인지 (예보 전 · 지난 날 · 오류 · 숨김이면 false). */
    public boolean hasForecast() {
        return isVisible() && !getStyleClass().contains("weather-chip-muted");
    }

    public String summary() {
        return text.getText();
    }

    private void show(Ikon glyph, String summary, String detail, boolean muted) {
        icon.setIconCode(glyph);
        text.setText(summary);
        tooltip.setText(detail);
        getStyleClass().remove("weather-chip-muted");
        if (muted) {
            getStyleClass().add("weather-chip-muted");
        }
        setVisible(true);
        setManaged(true);
    }

    /** WMO 날씨 코드 → Weather Icons. */
    static Ikon iconFor(int code) {
        return switch (code) {
            case 0 -> WeatherIcons.DAY_SUNNY;
            case 1 -> WeatherIcons.DAY_SUNNY_OVERCAST;
            case 2 -> WeatherIcons.DAY_CLOUDY;
            case 3 -> WeatherIcons.CLOUDY;
            case 45, 48 -> WeatherIcons.FOG;
            case 51, 53, 55, 56, 57 -> WeatherIcons.SPRINKLE;
            case 61, 63, 65 -> WeatherIcons.RAIN;
            case 66, 67 -> WeatherIcons.RAIN_MIX;
            case 71, 73, 75, 77, 85, 86 -> WeatherIcons.SNOW;
            case 80, 81, 82 -> WeatherIcons.SHOWERS;
            case 95, 96, 99 -> WeatherIcons.THUNDERSTORM;
            default -> WeatherIcons.THERMOMETER;
        };
    }
}
