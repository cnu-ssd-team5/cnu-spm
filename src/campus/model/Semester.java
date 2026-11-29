package campus.model;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Objects;

/** 사용자가 이름과 기간을 정하는 학기. 시작일과 종료일을 모두 포함한다. */
public record Semester(String id, String name, LocalDate start, LocalDate end) {
    public Semester {
        id = Objects.requireNonNull(id, "학기 ID").strip();
        name = Objects.requireNonNull(name, "학기 이름").strip();
        if (id.isEmpty() || name.isEmpty()) throw new IllegalArgumentException("학기 이름을 입력해 주세요.");
        if (name.equalsIgnoreCase("학기 미지정")) throw new IllegalArgumentException("'학기 미지정' 대신 학기 이름을 입력해 주세요.");
        Objects.requireNonNull(start, "학기 시작일");
        Objects.requireNonNull(end, "학기 종료일");
        if (end.isBefore(start)) throw new IllegalArgumentException("종료일은 시작일보다 빠를 수 없습니다.");
    }

    public boolean contains(LocalDate date) { return !date.isBefore(start) && !date.isAfter(end); }
    @Override public String toString() { return name; }

    /** 예전 XML의 고정 학기 ID만 변환한다. 신규 학기는 날짜를 직접 입력한다. */
    public static Semester legacy(String id) {
        if (!id.matches("[0-9]{4}-(spring|summer|fall|winter)"))
            throw new IllegalArgumentException("알 수 없는 학기입니다: " + id);
        int year = Integer.parseInt(id.substring(0, 4));
        String season = id.substring(5);
        LocalDate spring = weekday(LocalDate.of(year, 3, 2));
        LocalDate fall = weekday(LocalDate.of(year, 9, 1));
        LocalDate start = switch (season) {
            case "spring" -> spring;
            case "summer" -> spring.plusWeeks(16);
            case "fall" -> fall;
            default -> fall.plusWeeks(16);
        };
        LocalDate end = switch (season) {
            case "spring", "fall" -> start.plusWeeks(16).minusDays(1);
            case "summer" -> fall.minusDays(1);
            default -> weekday(LocalDate.of(year + 1, 3, 2)).minusDays(1);
        };
        return new Semester(id, year + "년 " + seasonLabel(season), start, end);
    }

    public String legacyFolderName() {
        return id.matches("[0-9]{4}-(spring|summer|fall|winter)")
                ? id.substring(0, 4) + "-" + seasonLabel(id.substring(5)) : null;
    }

    private static String seasonLabel(String season) {
        return switch (season) {
            case "spring" -> "1학기";
            case "summer" -> "여름방학";
            case "fall" -> "2학기";
            default -> "겨울방학";
        };
    }

    private static LocalDate weekday(LocalDate date) {
        while (date.getDayOfWeek() == DayOfWeek.SATURDAY || date.getDayOfWeek() == DayOfWeek.SUNDAY)
            date = date.plusDays(1);
        return date;
    }
}
