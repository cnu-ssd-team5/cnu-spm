package campus.model;
import campus.calendar.PlannerTime;


import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Personal schedules and date-specific exceptions, independent of the map UI. */
public final class PlannerModel {
    public enum Category {
        CLASS("수업"), CLUB("동아리"), GROUP("조별과제"),
        APPOINTMENT("약속"), LECTURE("특강"), OTHER("기타");

        private final String label;

        Category(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }

        public static Category fromLabel(String label) {
            for (Category category : values()) {
                if (category.toString().equals(label)) return category;
            }
            return OTHER;
        }
    }

    public record Event(String id, String title, String buildingId,
                        LocalTime start, LocalTime end, Category category,
                        DayOfWeek weekday, LocalDate date, String note,
                        String customCategory, String customPlace, Semester semester) {
        public static final String CUSTOM_PLACE_ID = "custom-place";

        public Event(String id, String title, String buildingId,
                     LocalTime start, LocalTime end, Category category,
                     DayOfWeek weekday, LocalDate date, String note) {
            this(id, title, buildingId, start, end, category, weekday, date, note, "", "", null);
        }

        public Event(String id, String title, String buildingId, LocalTime start, LocalTime end,
                     Category category, DayOfWeek weekday, LocalDate date, String note,
                     String customCategory, String customPlace) {
            this(id, title, buildingId, start, end, category, weekday, date, note, customCategory, customPlace, null);
        }

        public Event {
            id = requiredText(id, "일정 ID");
            title = requiredText(title, "일정 이름");
            customCategory = Objects.requireNonNullElse(customCategory, "").strip();
            customPlace = Objects.requireNonNullElse(customPlace, "").strip();
            buildingId = customPlace.isEmpty() ? requiredText(buildingId, "장소") : CUSTOM_PLACE_ID;
            Objects.requireNonNull(start, "시작 시각");
            Objects.requireNonNull(end, "종료 시각");
            Objects.requireNonNull(category, "일정 분류");
            if (!end.isAfter(start)) {
                throw new IllegalArgumentException("종료 시각은 시작 시각보다 늦어야 합니다.");
            }
            if ((weekday == null) == (date == null)) {
                throw new IllegalArgumentException("반복 요일 또는 일회성 날짜 중 하나를 지정해야 합니다.");
            }
            if (semester != null && category != Category.CLASS)
                throw new IllegalArgumentException("학기는 수업에만 지정할 수 있습니다.");
            note = Objects.requireNonNullElse(note, "");
        }

        public String categoryLabel() {
            return customCategory.isEmpty() ? category.toString() : customCategory;
        }

        public boolean recurring() {
            return weekday != null;
        }

        public String recurringGroup() {
            return id.startsWith("tt:") && id.lastIndexOf(':') > 3 ? id.substring(3, id.lastIndexOf(':')) : id;
        }

        public Event withSemester(Semester value) {
            return new Event(id, title, buildingId, start, end, category, weekday, date, note,
                    customCategory, customPlace, value);
        }

        boolean occursOn(LocalDate target) {
            return matchesDate(target) && (!recurring() || semester == null || semester.contains(target));
        }

        boolean matchesDate(LocalDate target) {
            return recurring() ? weekday == target.getDayOfWeek() : date.equals(target);
        }
    }

    public record Occurrence(Event event, LocalDate date, boolean canceled) {
        public Occurrence {
            Objects.requireNonNull(event, "일정");
            Objects.requireNonNull(date, "날짜");
            if (!event.occursOn(date)) {
                throw new IllegalArgumentException("해당 날짜에 발생하는 일정이 아닙니다.");
            }
        }
    }

    public record Pin(String id, String name, double lat, double lon) {
        public Pin {
            id = requiredText(id, "핀 ID");
            name = requiredText(name, "핀 이름");
            if (!id.startsWith("pin:")) {
                throw new IllegalArgumentException("핀 ID는 pin:으로 시작해야 합니다.");
            }
            if (!Double.isFinite(lat) || !Double.isFinite(lon)
                    || lat < -90 || lat > 90 || lon < -180 || lon > 180) {
                throw new IllegalArgumentException("핀의 위경도 좌표가 올바르지 않습니다.");
            }
        }
    }

    public enum TaskPriority {
        HIGH("높음"), NORMAL("보통"), LOW("낮음");

        private final String label;
        TaskPriority(String label) { this.label = label; }
        @Override public String toString() { return label; }
    }

    public enum TaskCategory {
        ASSIGNMENT("과제"), TODO("할일");

        private final String label;
        TaskCategory(String label) { this.label = label; }
        @Override public String toString() { return label; }
    }

    /** 화면과 저장 파일에서 공유하는 체크리스트 파스텔 색상. Swing에 의존하지 않는다. */
    public enum TaskColor {
        PINK("핑크", 0xF5CED7), PEACH("살구", 0xF6D8BE), LEMON("레몬", 0xF5EDB6), MINT("민트", 0xCEE8D9),
        SKY("하늘", 0xCDE4F5), LAVENDER("라벤더", 0xDDD4F2), LILAC("라일락", 0xEDCEE9), SAND("샌드", 0xE3DDD0);

        private final String label;
        private final int rgb;
        TaskColor(String label, int rgb) { this.label = label; this.rgb = rgb; }
        public int rgb() { return rgb; }
        @Override public String toString() { return label; }
        public static TaskColor defaultFor(TaskPriority priority) {
            return priority == TaskPriority.HIGH ? PINK : priority == TaskPriority.LOW ? MINT : PEACH;
        }
    }

    /** 하루 안의 10분 단위 체크리스트 시간. LocalTime.MAX는 24:00 종료를 뜻한다. */
    public record TaskTime(LocalTime start, LocalTime end) {
        public TaskTime {
            Objects.requireNonNull(start, "시작 시간");
            Objects.requireNonNull(end, "종료 시간");
            if (!end.isAfter(start) || !onGrid(start) || !end.equals(LocalTime.MAX) && !onGrid(end))
                throw new IllegalArgumentException("체크리스트 시간은 같은 날의 10분 단위로 지정해 주세요.");
        }
        private static boolean onGrid(LocalTime time) {
            return time.getMinute() % 10 == 0 && time.getSecond() == 0 && time.getNano() == 0;
        }
        public int startMinute() { return start.getHour() * 60 + start.getMinute(); }
        public int endMinute() { return end.equals(LocalTime.MAX) ? 1440 : end.getHour() * 60 + end.getMinute(); }
        public static TaskTime ofMinutes(int start, int end) {
            if (start < 0 || end > 1440 || end <= start) throw new IllegalArgumentException("시간 범위를 확인해 주세요.");
            return new TaskTime(LocalTime.of(start / 60, start % 60), end == 1440 ? LocalTime.MAX : LocalTime.of(end / 60, end % 60));
        }
    }

    public record Deadline(String id, String title, LocalDate date, String note,
                           boolean completed, LocalDate completedOn, TaskPriority priority,
                           LocalDate plannerDate, boolean deadlineLinked,
                           TaskCategory taskCategory, String courseTitle, TaskTime plannedTime, TaskColor color) {
        public Deadline {
            id = requiredText(id, "마감 일정 ID");
            title = requiredText(title, "마감 일정 이름");
            Objects.requireNonNull(date, "마감 날짜");
            Objects.requireNonNull(plannerDate, "플래너 날짜");
            if (!deadlineLinked) date = plannerDate;
            if (deadlineLinked && plannedTime != null) throw new IllegalArgumentException("시간 구간은 일일 체크리스트에 지정해 주세요.");
            note = Objects.requireNonNullElse(note, "");
            priority = Objects.requireNonNullElse(priority, TaskPriority.NORMAL);
            color = Objects.requireNonNullElse(color, TaskColor.defaultFor(priority));
            taskCategory = Objects.requireNonNullElse(taskCategory, TaskCategory.TODO);
            courseTitle = taskCategory == TaskCategory.ASSIGNMENT ? requiredText(courseTitle, "과제 과목") : "";
            if (!completed) completedOn = null;
        }

        public Deadline(String id, String title, LocalDate date, String note, boolean completed,
                        LocalDate completedOn, TaskPriority priority, LocalDate plannerDate, boolean deadlineLinked,
                        TaskCategory taskCategory, String courseTitle, TaskTime plannedTime) {
            this(id, title, date, note, completed, completedOn, priority, plannerDate, deadlineLinked, taskCategory, courseTitle, plannedTime, null);
        }

        public Deadline(String id, String title, LocalDate date, String note, boolean completed,
                        LocalDate completedOn, TaskPriority priority, LocalDate plannerDate, boolean deadlineLinked,
                        TaskCategory taskCategory, String courseTitle) {
            this(id, title, date, note, completed, completedOn, priority, plannerDate, deadlineLinked, taskCategory, courseTitle, null);
        }

        /** 과목명은 선택 당시 이름을 보관하고, 편집할 원문 제목과 구분한다. */
        public String displayTitle() {
            return taskCategory == TaskCategory.ASSIGNMENT ? "[" + courseTitle + "] " + title : title;
        }

        public Deadline(String id, String title, LocalDate date, String note, boolean completed,
                        LocalDate completedOn, TaskPriority priority, LocalDate plannerDate, boolean deadlineLinked) {
            this(id, title, date, note, completed, completedOn, priority, plannerDate, deadlineLinked, TaskCategory.TODO, "");
        }

        public Deadline(String id, String title, LocalDate date, String note, boolean completed,
                        LocalDate completedOn, TaskPriority priority) {
            this(id, title, date, note, completed, completedOn, priority, date, true);
        }

        public Deadline(String id, String title, LocalDate date, String note, boolean completed, LocalDate completedOn) {
            this(id, title, date, note, completed, completedOn, TaskPriority.NORMAL);
        }

        public Deadline(String id, String title, LocalDate date, String note, boolean completed) {
            this(id, title, date, note, completed, completed ? PlannerTime.today() : null);
        }
    }

    record Cancellation(String eventId, LocalDate date) { }

    private static final Comparator<Event> EVENT_ORDER = Comparator.comparing(Event::start)
            .thenComparing(Event::end).thenComparing(Event::title).thenComparing(Event::id);

    private final Map<String, Event> events = new LinkedHashMap<>();
    private final Map<String, Semester> semesters = new LinkedHashMap<>();
    private final Map<String, String> courseLinks = new LinkedHashMap<>();
    private final Set<String> favorites = new LinkedHashSet<>();
    private final Set<Cancellation> cancellations = new LinkedHashSet<>();
    private final Map<LocalDate, String> dayNotes = new LinkedHashMap<>();
    private final Map<String, String> buildingNames = new LinkedHashMap<>();
    private final Map<String, String> buildingNotes = new LinkedHashMap<>();
    private final Map<String, Pin> pins = new LinkedHashMap<>();
    private final Map<String, Deadline> deadlines = new LinkedHashMap<>();

    public PlannerModel() { }

    public synchronized List<Semester> semesters() {
        return semesters.values().stream().sorted(Comparator.comparing(Semester::start)
                .thenComparing(Semester::name).thenComparing(Semester::id)).toList();
    }

    public synchronized Semester semester(String id) { return semesters.get(id); }

    public synchronized Semester semesterFor(LocalDate date) {
        return semesters().stream().filter(term -> term.contains(date)).findFirst().orElse(null);
    }

    /** 선택 날짜의 학기에 등록된 과목명. 요일별 수업과 통합 여부에 관계없이 한 번만 표시한다. */
    public synchronized List<String> taskCourseTitles(LocalDate date) {
        Semester term = semesterFor(Objects.requireNonNull(date, "과목 기준 날짜"));
        if (term == null) return List.of();
        return events.values().stream().filter(event -> event.category() == Category.CLASS && term.equals(event.semester()))
                .map(Event::title).distinct().sorted().toList();
    }

    public synchronized void putSemester(Semester semester) {
        Objects.requireNonNull(semester, "학기");
        if (semesters.values().stream().anyMatch(old -> !old.id().equals(semester.id())     //다른 학기와 이름이 중복되는지 검사한다.
                && old.name().equalsIgnoreCase(semester.name())))
            throw new IllegalArgumentException("같은 이름의 학기가 있습니다.");
        semesters.put(semester.id(), semester);             //학기 ID를 기준으로 학기를 추가하거나 교체한다.
        events.replaceAll((id, event) -> event.semester() != null && event.semester().id().equals(semester.id())    // 수정한 학기에 연결된 수업들도 새 학기 정보로 교체한다.
                ? event.withSemester(semester) : event);
    }

    public synchronized long unassignedClasses() {
        return unassignedClassEvents().size();
    }

    public synchronized List<Event> unassignedClassEvents() {
        return events.values().stream().filter(event -> event.recurring() && event.category() == Category.CLASS
                && event.semester() == null).sorted(Comparator.comparing(Event::title)
                .thenComparingInt(event -> event.weekday().getValue()%7).thenComparing(EVENT_ORDER)).toList();
    }

    public synchronized void assignUnassignedClasses(Semester semester) {
        Semester term = Objects.requireNonNull(semesters.get(semester.id()), "등록된 학기");
        events.replaceAll((id, event) -> event.recurring() && event.category() == Category.CLASS
                && event.semester() == null ? event.withSemester(term) : event);
    }

    /** 수업과 날짜별 예외는 남기고 학기 연결만 해제한다. */
    public synchronized void removeSemester(String id) {
        if (semesters.remove(id) == null) return;
        events.replaceAll((key, event) -> event.semester() != null && event.semester().id().equals(id)
                ? event.withSemester(null) : event);
    }

    public synchronized List<Event> events() {
        return List.copyOf(events.values());
    }

    public synchronized Event event(String id) { return events.get(id); }

    /** 기존 요일별 ID는 바꾸지 않고 공통 과목 ID로 묶는다. */
    public synchronized Course course(String eventId) {
        Event event=events.get(eventId);
        if(event==null||!event.recurring()||event.category()!=Category.CLASS)return null;
        String linked=courseLinks.get(eventId);
        List<Event> sessions=events.values().stream().filter(e->e.recurring()&&e.category()==Category.CLASS)
                .filter(e->linked==null ? !courseLinks.containsKey(e.id())&&e.recurringGroup().equals(event.recurringGroup())
                        : linked.equals(courseLinks.get(e.id())))
                .sorted(Comparator.comparingInt((Event e)->e.weekday().getValue()%7).thenComparing(EVENT_ORDER)).toList();
        return new Course(linked==null?"legacy:"+event.recurringGroup():linked,sessions,linked!=null);
    }

    public synchronized List<Course> courses() {
        Map<String,Course> result=new LinkedHashMap<>();
        for(Event event:events.values()){
            Course course=course(event.id());if(course!=null)result.putIfAbsent(course.id(),course);
        }
        return result.values().stream().sorted(Comparator.comparing(Course::title).thenComparing(Course::id)).toList();
    }

    public synchronized Map<String,String> courseLinks(){return Map.copyOf(courseLinks);}

    private void validateCourse(List<Event> sessions) {
        if(sessions.isEmpty())throw new IllegalArgumentException("통합할 수업을 선택해 주세요.");
        Event first=sessions.get(0);
        if(sessions.stream().anyMatch(e->!e.recurring()||e.category()!=Category.CLASS
                ||!e.title().equals(first.title())||!Objects.equals(e.semester(),first.semester())))
            throw new IllegalArgumentException("과목명과 학기가 같은 반복 수업끼리 통합할 수 있습니다.");
    }

    /** XML 읽기와 편집 완료 시 검증한 연결을 한 번에 적용한다. */
    public synchronized void restoreCourseLinks(Map<String,String> links) {
        Map<String,List<Event>> groups=new LinkedHashMap<>();
        for(var entry:links.entrySet()){
            Event event=events.get(entry.getKey());
            if(event==null)throw new IllegalArgumentException("통합 수업의 일정을 찾을 수 없습니다: "+entry.getKey());
            String id=requiredText(entry.getValue(),"통합 과목 ID");
            groups.computeIfAbsent(id,key->new ArrayList<>()).add(event);
        }
        groups.values().forEach(this::validateCourse);
        courseLinks.clear();courseLinks.putAll(links);
    }

    public synchronized Course mergeCourses(java.util.Collection<String> eventIds) {
        Map<String,Event> selected=new LinkedHashMap<>();
        for(String id:eventIds){
            Course course=course(id);
            if(course==null)throw new IllegalArgumentException("반복 수업만 통합할 수 있습니다.");
            course.sessions().forEach(event->selected.put(event.id(),event));
        }
        List<Event> sessions=new ArrayList<>(selected.values());validateCourse(sessions);
        if(sessions.size()<2)throw new IllegalArgumentException("수업 시간대를 두 개 이상 선택해 주세요.");
        String id=sessions.stream().map(e->courseLinks.get(e.id())).filter(Objects::nonNull)
                .findFirst().orElseGet(()->"course:"+UUID.randomUUID());
        String note=String.join("\n\n",sessions.stream().map(Event::note).filter(text->!text.isBlank()).distinct().toList());
        for(Event event:sessions){
            events.put(event.id(),new Event(event.id(),event.title(),event.buildingId(),event.start(),event.end(),event.category(),
                    event.weekday(),null,note,event.customCategory(),event.customPlace(),event.semester()));
            courseLinks.put(event.id(),id);
        }
        return course(sessions.get(0).id());
    }

    public synchronized void unlinkCourse(String eventId) {
        String id=courseLinks.get(eventId);if(id!=null)courseLinks.values().removeIf(id::equals);
    }

    public synchronized List<Occurrence> occurrences(LocalDate date) {
        Objects.requireNonNull(date, "날짜");
        List<Event> matching = events.values().stream()
                .filter(event -> event.occursOn(date)).sorted(EVENT_ORDER).toList();
        List<Occurrence> result = new ArrayList<>(matching.size());
        for (Event event : matching) {
            boolean canceled = cancellations.contains(new Cancellation(event.id(), date));
            result.add(new Occurrence(event, date, canceled));
        }
        return List.copyOf(result);
    }
    
    public synchronized void putEvent(Event event) {
        Objects.requireNonNull(event, "일정");
        if (event.semester() != null) {
            Semester term = semesters.get(event.semester().id());
            if (term == null) { putSemester(event.semester()); term = event.semester(); }
            event = event.withSemester(term);
        }
        events.put(event.id(), event);
        if(!event.recurring()||event.category()!=Category.CLASS)courseLinks.remove(event.id());
        // 학기 기간을 줄였다 다시 늘려도 예외를 복원할 수 있게 요일/날짜가 바뀐 경우만 제거한다.
        Event stored = event;
        cancellations.removeIf(value -> value.eventId().equals(stored.id()) && !stored.matchesDate(value.date()));
    }

    public synchronized void removeEvent(String id) {
        String eventId = requiredText(id, "일정 ID");
        events.remove(eventId);
        courseLinks.remove(eventId);
        cancellations.removeIf(value -> value.eventId().equals(eventId));
    }

    public synchronized boolean isFavorite(String buildingId) {
        return favorites.contains(buildingId);
    }

    public synchronized void toggleFavorite(String buildingId) {
        String id = requiredText(buildingId, "건물 ID");
        if (!favorites.remove(id)) {
            favorites.add(id);
        }
    }

    public synchronized Set<String> favorites() {
        return Set.copyOf(favorites);
    }

    public synchronized void toggleCancellation(String eventId, LocalDate date) {
        String id = requiredText(eventId, "일정 ID");
        Event event = events.get(id);
        Objects.requireNonNull(date, "날짜");
        if (event == null || !event.occursOn(date)) {
            throw new IllegalArgumentException("해당 날짜의 일정을 찾을 수 없습니다.");
        }
        Cancellation key = new Cancellation(id, date);
        if (!cancellations.remove(key)) {
            cancellations.add(key);
        }
    }

    public synchronized String dayNote(LocalDate date) {
        return dayNotes.getOrDefault(Objects.requireNonNull(date, "날짜"), "");
    }

    public synchronized void setDayNote(LocalDate date, String text) {
        Objects.requireNonNull(date, "날짜");
        Objects.requireNonNull(text, "메모");
        if (text.isBlank()) {
            dayNotes.remove(date);
        } else {
            dayNotes.put(date, text);
        }
    }

    public synchronized void renameBuilding(String buildingId, String name) {
        buildingNames.put(requiredText(buildingId, "건물 ID"), requiredText(name, "건물 이름"));
    }

    public synchronized Map<String, String> buildingNames() {
        return Map.copyOf(buildingNames);
    }

    public synchronized String buildingNote(String id) {
        return buildingNotes.getOrDefault(id, "");
    }

    public synchronized void setBuildingNote(String id, String note) {
        String key = requiredText(id, "건물 ID");
        if (note.isBlank()) buildingNotes.remove(key);
        else buildingNotes.put(key, note);
    }

    synchronized Map<String, String> buildingNotes() {
        return Map.copyOf(buildingNotes);
    }

    public synchronized List<Pin> pins() {
        return List.copyOf(pins.values());
    }

    public synchronized void putPin(Pin pin) {
        Objects.requireNonNull(pin, "핀");
        pins.put(pin.id(), pin);
    }

    public synchronized void removePin(String id) {
        String pinId = requiredText(id, "핀 ID");
        if (pins.remove(pinId) == null) return;
        favorites.remove(pinId);
        buildingNames.remove(pinId);
        List<String> related = events.values().stream().filter(event -> event.buildingId().equals(pinId))
                .map(Event::id).toList();
        related.forEach(this::removeEvent);
    }

    public synchronized List<Event> conflicts(Event candidate) {
        Objects.requireNonNull(candidate, "일정");
        return events.values().stream()
                .filter(event -> !event.id().equals(candidate.id()))
                .filter(event -> candidate.start().isBefore(event.end()) && event.start().isBefore(candidate.end()))
                .filter(event -> overlapOnDate(candidate, event))
                .sorted(EVENT_ORDER).toList();
    }

    private boolean activeOn(Event event, LocalDate date) {
        return event.occursOn(date) && !cancellations.contains(new Cancellation(event.id(), date));
    }

    private boolean overlapOnDate(Event candidate, Event existing) {
        if (!candidate.recurring()) {
            return activeOn(candidate, candidate.date()) && activeOn(existing, candidate.date());
        }
        if (!existing.recurring()) {
            return activeOn(candidate, existing.date()) && activeOn(existing, existing.date());
        }
        if (candidate.weekday() != existing.weekday()) return false;
        Semester a = candidate.semester(), b = existing.semester();
        if (a == null && b == null) return true;
        LocalDate start = a == null ? b.start() : b == null ? a.start()
                : a.start().isAfter(b.start()) ? a.start() : b.start();
        LocalDate end = a == null ? b.end() : b == null ? a.end()
                : a.end().isBefore(b.end()) ? a.end() : b.end();
        if (end.isBefore(start)) return false;
        long offset = Math.floorMod(candidate.weekday().getValue() - start.getDayOfWeek().getValue(), 7);
        if (ChronoUnit.DAYS.between(start, end) < offset) return false;
        for (LocalDate date = start.plusDays(offset); ; date = date.plusWeeks(1)) {
            if (activeOn(candidate, date) && activeOn(existing, date)) return true;
            if (ChronoUnit.DAYS.between(date, end) < 7) return false;
        }
    }

    public synchronized List<Deadline> deadlines() {
        return deadlines.values().stream().filter(Deadline::deadlineLinked).sorted(Comparator.comparing(Deadline::date)
                .thenComparing(Deadline::completed).thenComparing(Deadline::displayTitle)
                .thenComparing(Deadline::id)).toList();
    }

    public synchronized List<Deadline> deadlines(LocalDate date) {
        Objects.requireNonNull(date, "마감 날짜");
        return deadlines().stream().filter(deadline -> deadline.date().equals(date)).toList();
    }

    public synchronized List<Deadline> plannerTasks(LocalDate date) {
        Objects.requireNonNull(date, "플래너 날짜");
        return deadlines.values().stream().filter(task -> task.plannerDate().equals(date)).toList();
    }

    synchronized List<Deadline> allTasks() {
        return List.copyOf(deadlines.values());
    }

    public synchronized void putDeadline(Deadline deadline) {
        Objects.requireNonNull(deadline, "마감 일정");
        deadlines.put(deadline.id(), deadline);
    }

    public synchronized void removeDeadline(String id) {
        deadlines.remove(requiredText(id, "마감 일정 ID"));
    }

    public synchronized void toggleDeadline(String id) {
        Deadline deadline = deadlines.get(requiredText(id, "마감 일정 ID"));
        if (deadline == null) throw new IllegalArgumentException("마감 일정을 찾을 수 없습니다.");
        boolean completed = !deadline.completed();
        deadlines.put(deadline.id(), new Deadline(deadline.id(), deadline.title(), deadline.date(),
                deadline.note(), completed, completed ? PlannerTime.today() : null, deadline.priority(),
                deadline.plannerDate(), deadline.deadlineLinked(), deadline.taskCategory(), deadline.courseTitle(), deadline.plannedTime(), deadline.color()));
    }

    /** Merge a shared planner without replacing existing personal records. */
    public void mergeFrom(PlannerModel incoming) {
        Objects.requireNonNull(incoming, "가져올 일정");
        if (incoming == this) return;
        List<Event> sharedEvents;
        List<Pin> sharedPins;
        List<Deadline> sharedDeadlines;
        Map<String, String> sharedNames;
        Set<String> sharedFavorites;
        Set<Cancellation> sharedCancellations;
        Map<LocalDate, String> sharedNotes;
        List<Semester> sharedSemesters;
        Map<String,String> sharedCourseLinks;
        // Copy before locking this model so two simultaneous reciprocal imports cannot deadlock.
        synchronized (incoming) {
            sharedEvents = incoming.events();
            sharedPins = incoming.pins();
            sharedDeadlines = incoming.allTasks();
            sharedNames = incoming.buildingNames();
            sharedFavorites = incoming.favorites();
            sharedCancellations = incoming.cancellations();
            sharedNotes = incoming.dayNotes();
            sharedSemesters = incoming.semesters();
            sharedCourseLinks = incoming.courseLinks();
        }
        synchronized (this) {
            Map<String, Semester> importedTerms = new LinkedHashMap<>();
            for (Semester term : sharedSemesters) importedTerms.put(term.id(), importSemester(term));
            sharedEvents = sharedEvents.stream().map(event -> event.semester() == null ? event
                    : event.withSemester(importedTerms.get(event.semester().id()))).toList();
            Map<String, String> placeIds = new LinkedHashMap<>();
            for (Pin pin : sharedPins) {
                Pin matching = pins.values().stream().filter(existing -> existing.name().equals(pin.name())
                        && Double.compare(existing.lat(), pin.lat()) == 0
                        && Double.compare(existing.lon(), pin.lon()) == 0).findFirst().orElse(null);
                String id = matching != null ? matching.id()
                        : pins.containsKey(pin.id()) ? "pin:" + UUID.randomUUID() : pin.id();
                placeIds.put(pin.id(), id);
                if (matching == null) pins.put(id, new Pin(id, pin.name(), pin.lat(), pin.lon()));
            }
            Map<String, String> eventIds = new LinkedHashMap<>();
            mergeCourseGroups(sharedEvents, placeIds, eventIds);
            for (Event event : sharedEvents) {
                if (eventIds.containsKey(event.id())) continue;
                String placeId = placeIds.getOrDefault(event.buildingId(), event.buildingId());
                Event candidate = copyEvent(event, event.id(), placeId);
                Event matching = events.values().stream()
                        .filter(existing -> copyEvent(candidate, existing.id(), placeId).equals(existing))
                        .findFirst().orElse(null);
                String id = matching != null ? matching.id()
                        : events.containsKey(event.id()) ? UUID.randomUUID().toString() : event.id();
                eventIds.put(event.id(), id);
                if (matching == null) {
                    events.put(id, copyEvent(event, id, placeId));
                }
            }
            for (Deadline deadline : sharedDeadlines) {
                Deadline matching = deadlines.values().stream()
                        .filter(existing -> copyDeadline(deadline, existing.id()).equals(existing))
                        .findFirst().orElse(null);
                if (matching != null) continue;
                String id = deadlines.containsKey(deadline.id()) ? UUID.randomUUID().toString() : deadline.id();
                deadlines.put(id, copyDeadline(deadline, id));
            }
            Map<String,List<String>> importedCourses=new LinkedHashMap<>();
            sharedCourseLinks.forEach((eventId,courseId)->importedCourses.computeIfAbsent(courseId,key->new ArrayList<>()).add(eventIds.get(eventId)));
            for(List<String> members:importedCourses.values()){
                if(members.size()>1)mergeCourses(members);
                else if(!members.isEmpty()&&course(members.get(0))!=null){
                    String eventId=members.get(0);
                    courseLinks.putIfAbsent(eventId,"course:"+UUID.randomUUID());
                }
            }
            sharedNames.forEach((id,name)->buildingNames.putIfAbsent(placeIds.getOrDefault(id,id),name));
            sharedFavorites.forEach(id -> favorites.add(placeIds.getOrDefault(id, id)));
            for (Cancellation cancellation : sharedCancellations) {
                String id = eventIds.get(cancellation.eventId());
                Event event = events.get(id);
                if (event != null && event.matchesDate(cancellation.date())) {
                    cancellations.add(new Cancellation(id, cancellation.date()));
                }
            }
            sharedNotes.forEach((date, text) -> dayNotes.merge(date, text, (existing, added) -> {
                if (existing.contains(added)) return existing;
                if (added.contains(existing)) return added;
                return existing + "\n\n---\n\n" + added;
            }));
        }
    }

    private static Event copyEvent(Event event, String id, String placeId) {
        return new Event(id, event.title(), placeId, event.start(), event.end(), event.category(),
                event.weekday(), event.date(), event.note(), event.customCategory(), event.customPlace(), event.semester());
    }

    private Semester importSemester(Semester incoming) {
        Semester matching = semesters.values().stream().filter(term -> term.name().equalsIgnoreCase(incoming.name())
                && term.start().equals(incoming.start()) && term.end().equals(incoming.end())).findFirst().orElse(null);
        if (matching != null) return matching;
        Semester identified = semesters.get(incoming.id());
        if (identified != null && identified.start().equals(incoming.start()) && identified.end().equals(incoming.end())
                && identified.name().startsWith(incoming.name() + " (가져옴 ")) return identified;
        String id = semesters.containsKey(incoming.id()) ? UUID.nameUUIDFromBytes((incoming.id() + "\n" + incoming.name()
                + "\n" + incoming.start() + "\n" + incoming.end()).getBytes(StandardCharsets.UTF_8)).toString() : incoming.id();
        Semester previous = semesters.get(id);
        if (previous != null && previous.start().equals(incoming.start()) && previous.end().equals(incoming.end())) return previous;
        if (previous != null) id = UUID.randomUUID().toString();
        String name = incoming.name();
        for (int number = 2; ; number++) {
            String choice = name;
            if (semesters.values().stream().noneMatch(term -> term.name().equalsIgnoreCase(choice))) break;
            name = incoming.name() + " (가져옴 " + number + ")";
        }
        Semester result = new Semester(id, name, incoming.start(), incoming.end());
        putSemester(result);
        return result;
    }

    private void mergeCourseGroups(List<Event> shared,
                                   Map<String, String> places, Map<String, String> ids) {
        Map<String, List<Event>> groups = new LinkedHashMap<>();
        for (Event event : shared) {
            if (!event.recurring()) continue;
            boolean grouped = event.id().startsWith("tt:") || shared.stream()
                    .anyMatch(other -> other.recurring() && other.id().startsWith("tt:" + event.id() + ":"));
            if (grouped) groups.computeIfAbsent(event.recurringGroup(),
                    ignored -> new ArrayList<>()).add(event);
        }
        for (Map.Entry<String, List<Event>> entry : groups.entrySet()) {
            List<Event> proposed = entry.getValue().stream().map(event -> copyEvent(event, event.id(),
                    places.getOrDefault(event.buildingId(), event.buildingId()))).toList();
            Map<String, List<Event>> candidates = new LinkedHashMap<>();
            events.values().stream().filter(Event::recurring)
                    .forEach(event -> candidates.computeIfAbsent(event.recurringGroup(), ignored -> new ArrayList<>()).add(event));
            String targetRoot = null;
            // Prefer an already imported whole group, preserving idempotence after ID remapping.
            for (Map.Entry<String, List<Event>> candidate : candidates.entrySet()) {
                if (proposed.stream().allMatch(event -> matchingEvent(event, candidate.getValue()) != null)) {
                    targetRoot = candidate.getKey(); break;
                }
            }
            if (targetRoot == null) {
                List<Event> sameRoot = candidates.get(entry.getKey());
                if (sameRoot != null && proposed.stream().allMatch(event -> sameRoot.stream().allMatch(old ->
                        event.title().equals(old.title()) && event.buildingId().equals(old.buildingId())
                        && event.start().equals(old.start()) && event.end().equals(old.end())
                        && event.category() == old.category() && event.note().equals(old.note())
                        && Objects.equals(event.semester(), old.semester())
                        && event.customCategory().equals(old.customCategory())
                        && event.customPlace().equals(old.customPlace())))) {
                    targetRoot = entry.getKey();
                }
            }
            if (targetRoot == null) {
                String incomingRoot = entry.getKey();
                boolean collision = events.values().stream().anyMatch(event -> event.recurringGroup().equals(incomingRoot));
                targetRoot = collision ? UUID.randomUUID().toString() : incomingRoot;
            }
            List<Event> existingGroup = candidates.getOrDefault(targetRoot, List.of());
            for (Event event : proposed) {
                Event matching = matchingEvent(event, existingGroup);
                String targetId = matching != null ? matching.id()
                        : targetRoot.equals(entry.getKey()) && !events.containsKey(event.id()) ? event.id()
                        : "tt:" + targetRoot + ":" + event.weekday().name();
                ids.put(event.id(), targetId);
                if (matching == null) {
                    events.put(targetId, copyEvent(event, targetId, event.buildingId()));
                }
            }
        }
    }

    private static boolean sameEvent(Event left, Event right) {
        return copyEvent(left, right.id(), left.buildingId()).equals(right);
    }
    private static Event matchingEvent(Event candidate, List<Event> events) {
        return events.stream().filter(event -> sameEvent(candidate, event)).findFirst().orElse(null);
    }

    private static Deadline copyDeadline(Deadline deadline, String id) {
        return new Deadline(id, deadline.title(), deadline.date(), deadline.note(),
                deadline.completed(), deadline.completedOn(), deadline.priority(),
                deadline.plannerDate(), deadline.deadlineLinked(), deadline.taskCategory(), deadline.courseTitle(), deadline.plannedTime(), deadline.color());
    }

    synchronized Set<Cancellation> cancellations() {
        return Set.copyOf(cancellations);
    }

    synchronized void restoreCancellation(String eventId, LocalDate date) {
        Event event = events.get(eventId);
        if (event != null && event.matchesDate(date)) cancellations.add(new Cancellation(eventId, date));
    }

    synchronized Map<LocalDate, String> dayNotes() {
        return Map.copyOf(dayNotes);
    }

    private static String requiredText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + "을(를) 입력해야 합니다.");
        }
        return value.strip();
    }
}
