package campus.model;

import campus.model.PlannerModel.Event;
import java.util.List;
import java.util.Objects;

/** 한 과목의 공통 식별자와 요일별 수업 시간. 시간·장소·휴강은 각 Event가 유지한다. */
public record Course(String id, List<Event> sessions, boolean linked) {
    public Course {
        Objects.requireNonNull(id,"과목 ID");sessions=List.copyOf(sessions);
        if(sessions.isEmpty())throw new IllegalArgumentException("수업 시간이 없는 과목입니다.");
    }
    public String title(){return sessions.get(0).title();}
    public Semester semester(){return sessions.get(0).semester();}
}
