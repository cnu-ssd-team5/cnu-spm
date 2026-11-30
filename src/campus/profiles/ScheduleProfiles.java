package campus.profiles;

import campus.model.PlannerModel;
import campus.model.PlannerStore;
import campus.model.PlannerStore.NamedSchedule;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 이름이 있는 시간표를 개별 XML에 보관한다. */
public final class ScheduleProfiles {
    public record Profile(UUID id, String name, PlannerModel model) {
        @Override public String toString() { return name; }
    }

    private final Path directory;
    private final Map<UUID, Profile> profiles = new LinkedHashMap<>();
    private final List<String> unreadable = new ArrayList<>();

    public ScheduleProfiles(Path directory) throws IOException {
        this.directory = directory;
        if (Files.notExists(directory)) return;
        try (var files = Files.newDirectoryStream(directory, "*.xml")) {
            for (Path file : files) {
                try {
                    String filename = file.getFileName().toString();
                    UUID id = UUID.fromString(filename.substring(0, filename.length() - 4));
                    NamedSchedule schedule = PlannerStore.loadProfileSchedule(file);
                    profiles.put(id, new Profile(id, schedule.name(), schedule.model()));
                } catch (IllegalArgumentException | IOException ex) {
                    unreadable.add(file.getFileName().toString());
                }
            }
        }
    }

    public List<Profile> all() {
        return profiles.values().stream().sorted(Comparator.comparing(Profile::name)).toList();
    }

    public List<String> unreadableFiles() { return List.copyOf(unreadable); }

    public Profile find(String name) {
        return all().stream().filter(f -> f.name().equalsIgnoreCase(name.strip())).findFirst().orElse(null);
    }

    public Path file(Profile profile) { return directory.resolve(profile.id() + ".xml"); }

    /** "기본시간표", "기본 시간 표"처럼 띄어쓰기만 다른 이름도 기본 시간표와 헷갈리므로 사용할 수 없습니다. */
    public static boolean isReservedName(String name) {
        return name != null && name.replaceAll("\\s", "").equals("기본시간표");
    }

    public void save(Profile profile) throws IOException {
        PlannerStore.saveProfileSchedule(file(profile), new NamedSchedule(profile.name(), profile.model()));
    }

    public Profile importSchedule(String name, PlannerModel incoming) throws IOException {
        String cleanName = cleanName(name);
        Profile existing = find(cleanName);
        if (existing == null && isReservedName(cleanName))
            throw new IllegalArgumentException("다른 시간표 이름을 입력해 주세요.");
        UUID id = existing == null ? UUID.randomUUID() : existing.id();
        PlannerModel merged = new PlannerModel();
        if (existing != null) merged.mergeFrom(existing.model());
        merged.mergeFrom(incoming);
        Profile saved = new Profile(id, existing == null ? cleanName : existing.name(), merged);
        save(saved);
        profiles.put(id, saved);
        return saved;
    }

    /** 파일 위치(고유 번호)는 그대로 두고 파일 안의 이름만 바꿉니다. */
    public Profile rename(Profile profile, String name) throws IOException {
        Profile current = profiles.get(profile.id());
        if (current == null) throw new IllegalArgumentException("이미 삭제된 시간표입니다.");
        String cleanName = cleanName(name);
        Profile other = find(cleanName);
        if (isReservedName(cleanName) || (other != null && !other.id().equals(current.id())))
            throw new IllegalArgumentException("이미 사용 중인 시간표 이름입니다.");
        Profile renamed = new Profile(current.id(), cleanName, current.model());
        save(renamed);
        profiles.put(renamed.id(), renamed);
        return renamed;
    }

    /** 시간표 파일을 지웁니다. 파일을 지우지 못하면 목록에도 그대로 남깁니다. */
    public void delete(Profile profile) throws IOException {
        Path file = file(profile);
        Files.deleteIfExists(file);
        profiles.remove(profile.id());
        try {
            Files.deleteIfExists(file.resolveSibling(file.getFileName() + ".reminders.properties")); // 예전 버전이 남긴 알림 기록
        } catch (IOException ignored) {
            // 시간표는 이미 지워졌고, 남은 알림 기록은 더 이상 쓰이지 않습니다.
        }
    }

    private static String cleanName(String name) {
        String cleanName = name == null ? "" : name.strip();
        if (cleanName.isEmpty() || cleanName.codePointCount(0, cleanName.length()) > 40
                || cleanName.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("시간표 이름은 1~40자로 입력해 주세요.");
        }
        return cleanName;
    }
}
