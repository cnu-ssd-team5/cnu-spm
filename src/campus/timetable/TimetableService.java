package campus.timetable;

import campus.model.PlannerModel;
import campus.calendar.PlannerTime;
import campus.model.PlannerModel.Event;
import campus.model.PlannerModel.Category;
import campus.model.Semester;
import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;

/** 여러 요일을 기존 Event 여러 개로 저장하여 지도·휴강·XML 형식을 유지한다. */
public final class TimetableService {
    private PlannerModel model;
    private LocalDate weekStart;
    private Semester semester;
    public void semester(Semester value) { semester = value; }
    public void weekOf(LocalDate date) {
        weekStart = sunday(date);
    }
    /** 상단 주간 날짜와 같이 일요일부터 토요일까지를 한 주로 본다. */
    public static LocalDate sunday(LocalDate date) {
        return date.with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY));
    }
    public LocalDate dateFor(DayOfWeek day) {
        return (weekStart == null ? sunday(PlannerTime.today()) : weekStart).plusDays(day.getValue() % 7);
    }
    public List<PlannerModel.Occurrence> occurrences(DayOfWeek day) {
        return model.occurrences(dateFor(day)).stream().filter(occurrence -> semester == null
                || occurrence.event().category() != Category.CLASS || occurrence.event().semester() != null
                && occurrence.event().semester().id().equals(semester.id())).toList();
    }
    public List<Event> visibleEvents() {
        List<Event> result = new ArrayList<>();
        for (DayOfWeek day : DayOfWeek.values())
            occurrences(day).forEach(o -> result.add(o.event()));
        return List.copyOf(result);
    }
    public Event prepareOnce(Event original, String title, String building, LocalTime start,
                             LocalTime end, Category category, LocalDate date, String note) {
        return prepareOnce(original, title, building, start, end, category, date, note, "", "");
    }
    public Event prepareOnce(Event original, String title, String building, LocalTime start,
                             LocalTime end, Category category, LocalDate date, String note,
                             String customCategory, String customPlace) {
        return prepareOnce(original, title, building, start, end, category, date, note, customCategory, customPlace,
                original == null ? semester : original.semester());
    }
    public Event prepareOnce(Event original, String title, String building, LocalTime start,
                             LocalTime end, Category category, LocalDate date, String note,
                             String customCategory, String customPlace, Semester term) {
        String id = original != null && !original.recurring() ? original.id() : UUID.randomUUID().toString();
        return new Event(id, title, building, start, end, category, null, date, note, customCategory, customPlace,
                category == Category.CLASS ? term : null);
    }
    public TimetableService(PlannerModel model) { this.model=model; }
    void setModel(PlannerModel model) { this.model = model; }
    public List<Event> group(Event event) {
        if(event==null)return List.of();
        if (!event.recurring()) return List.of(event);
        campus.model.Course course=model.course(event.id());
        if(course!=null)return course.sessions();
        String root=root(event);
        return model.events().stream().filter(Event::recurring)
                .filter(e->e.id().equals(root)||e.id().startsWith("tt:"+root+":")).toList();
    }
    private static String root(Event e) { return e.id().startsWith("tt:")?e.id().substring(3,e.id().lastIndexOf(':')):e.id(); }
    public List<Event> prepare(Event original,String title,String building,LocalTime start,LocalTime end,
                               Category category,Set<DayOfWeek> days,String note) {
        return prepare(original, title, building, start, end, category, days, note, "", "");
    }
    public List<Event> prepare(Event original,String title,String building,LocalTime start,LocalTime end,
                               Category category,Set<DayOfWeek> days,String note,String customCategory,String customPlace) {
        return prepare(original, title, building, start, end, category, days, note, customCategory, customPlace,
                original == null ? semester : original.semester());
    }
    public List<Event> prepare(Event original,String title,String building,LocalTime start,LocalTime end,
                               Category category,Set<DayOfWeek> days,String note,String customCategory,String customPlace,Semester term) {
        if(days.isEmpty())throw new IllegalArgumentException("요일을 하나 이상 선택하세요.");
        List<Event> old=group(original);
        campus.model.Course course=original==null?null:model.course(original.id());
        String prefix="tt:"+(original==null?UUID.randomUUID():root(original))+":";
        List<Event> result=new ArrayList<>();
        for(DayOfWeek day:new TreeSet<>(days)) {
            if(course!=null&&course.linked()){
                List<Event> existing=old.stream().filter(e->e.weekday()==day).toList();
                if(!existing.isEmpty()){
                    for(Event session:existing){
                        boolean editing=session.id().equals(original.id());
                        result.add(new Event(session.id(),title,editing?building:session.buildingId(),
                                editing?start:session.start(),editing?end:session.end(),category,day,null,note,customCategory,
                                editing?customPlace:session.customPlace(),category==Category.CLASS?term:null));
                    }
                    continue;
                }
            }
            String id=old.stream().filter(e->e.weekday()==day).map(Event::id).findFirst().orElse(prefix+day.name());
            if(model.event(id)!=null&&!old.stream().map(Event::id).toList().contains(id))id=UUID.randomUUID().toString();
            result.add(new Event(id,title,building,start,end,category,day,null,note,customCategory,customPlace,
                    category == Category.CLASS ? term : null));
        }
        return List.copyOf(result);
    }
    public boolean overlaps(Event original,List<Event> proposed) {
        Set<String> excluded=new HashSet<>();group(original).forEach(e->excluded.add(e.id()));
        return proposed.stream().flatMap(p->model.conflicts(p).stream()).anyMatch(e->!excluded.contains(e.id()));
    }
    public void apply(Event original,List<Event> proposed) {
        synchronized(model) {
            campus.model.Course course=original==null?null:model.course(original.id());
            List<Event> old=group(original);
            // 새 시간표 그룹은 요일별 ID가 안정적이므로 시간 수정 시 휴강 예외가 유지된다.
            Set<String> ids=new HashSet<>();proposed.forEach(e->ids.add(e.id()));
            old.stream().filter(e->!ids.contains(e.id())).forEach(e->model.removeEvent(e.id()));
            proposed.forEach(model::putEvent);
            if(course!=null&&course.linked()){
                Map<String,String> links=new LinkedHashMap<>(model.courseLinks());
                proposed.stream().filter(e->e.recurring()&&e.category()==Category.CLASS).forEach(e->links.put(e.id(),course.id()));
                model.restoreCourseLinks(links);
            }else if(course!=null&&proposed.size()>1&&proposed.stream().allMatch(e->e.recurring()&&e.category()==Category.CLASS)
                    &&proposed.stream().map(Event::recurringGroup).distinct().count()>1){
                // 다른 과목이 기존 요일 ID를 쓰고 있으면 새 ID를 발급한 시간대도 같은 과목에 연결한다.
                model.mergeCourses(proposed.stream().map(Event::id).toList());
            }
        }
    }
    public void delete(Event original) { group(original).forEach(e->model.removeEvent(e.id())); }
}
