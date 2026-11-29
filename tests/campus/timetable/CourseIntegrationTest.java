package campus.timetable;

import campus.folder.*;
import campus.map.CampusMap;
import campus.model.*;
import campus.model.PlannerModel.*;
import java.io.IOException;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;

/** 시간대가 다른 수업의 통합·편집·자료·휴강·XML·공유를 실제 모델로 검증한다. */
public final class CourseIntegrationTest {
    private static int passed,failed;
    private static Path output;
    private static CampusMap map;
    private static final LocalDate MONDAY=LocalDate.of(2027,3,1);
    private static final Semester TERM=new Semester("first","2027년 1학기",MONDAY,MONDAY.plusWeeks(15));
    private interface Check{void run()throws Exception;}
    private static void test(String name,Check run){try{run.run();passed++;System.out.println("PASS "+name);}catch(Throwable ex){failed++;System.out.println("FAIL "+name);ex.printStackTrace();}}
    private static void ok(boolean value,String text){if(!value)throw new AssertionError(text);}
    private static void rejects(Check run)throws Exception{try{run.run();throw new AssertionError("invalid merge accepted");}catch(IllegalArgumentException expected){ }}
    private static Event event(String id,String title,String place,DayOfWeek day,int end,Semester term,String note){return new Event(id,title,place,LocalTime.of(13,0),LocalTime.of(end,0),Category.CLASS,day,null,note,"","",term);}
    private static final class Fixture {
        final PlannerModel model=new PlannerModel();final TimetableService service=new TimetableService(model);
        final Event monday=event("mon","기초통계학","w1",DayOfWeek.MONDAY,15,TERM,"월 메모");
        final Event wednesday=event("wed","기초통계학","w2",DayOfWeek.WEDNESDAY,14,TERM,"수 메모");
        Fixture(){model.putEvent(monday);model.putEvent(wednesday);service.weekOf(MONDAY);}
        Course merge(){return model.mergeCourses(List.of("mon","wed"));}
        List<Event> prepare(String id,String title,int start,int end,Set<DayOfWeek> days){Event e=model.event(id);return service.prepare(e,title,e.buildingId(),LocalTime.of(start,0),LocalTime.of(end,0),Category.CLASS,days,e.note(),"","",e.semester());}
    }
    public static void main(String[] args)throws Exception{
        output=Path.of(args[1]).toAbsolutePath().getParent();map=CampusMap.load(Path.of(args[0]));
        test("separate-registration-creates-separate-event-and-course",()->{Fixture f=new Fixture();ok(f.model.events().size()==2&&f.model.courses().size()==2,"separate registration already merged");});
        test("editing-an-unlinked-legacy-course-keeps-its-original-id",()->{
            Fixture f=new Fixture();f.service.apply(f.monday,f.prepare("mon","기초통계학",12,15,Set.of(DayOfWeek.MONDAY)));ok(f.model.event("mon")!=null&&f.model.event("mon").start().getHour()==12,"legacy edit changed event id");
        });
        test("new-weekday-id-collision-does-not-overwrite-another-linked-course",()->{
            Fixture f=new Fixture();Event friday=event("tt:mon:FRIDAY","기초통계학","w2",DayOfWeek.FRIDAY,14,TERM,"");Event extra=event("external","기초통계학","w2",DayOfWeek.THURSDAY,14,TERM,"");f.model.putEvent(friday);f.model.putEvent(extra);f.model.restoreCourseLinks(Map.of(friday.id(),"course:existing",extra.id(),"course:existing"));
            f.service.apply(f.monday,f.prepare("mon","기초통계학",13,15,Set.of(DayOfWeek.MONDAY,DayOfWeek.FRIDAY)));
            ok(f.model.event(friday.id()).equals(friday)&&f.model.course(friday.id()).id().equals("course:existing"),"unrelated course overwritten");
            ok(f.model.course("mon").sessions().size()==2&&f.model.events().size()==5,"new weekday lost its shared course identity");
        });
        test("merge-shares-one-course-with-different-times-and-places",()->{
            Fixture f=new Fixture();Course course=f.merge();ok(course.linked()&&course.sessions().size()==2&&f.model.courses().size()==1,"course not unified");
            ok(f.model.course("mon").id().equals(f.model.course("wed").id()),"different course identity");
            ok(f.model.event("mon").end().getHour()==15&&f.model.event("wed").end().getHour()==14&&f.model.event("wed").buildingId().equals("w2"),"time or place overwritten");
        });
        test("merge-keeps-event-ids-cancellations-and-both-notes",()->{
            Fixture f=new Fixture();f.model.toggleCancellation("wed",MONDAY.plusDays(2));f.merge();
            ok(f.model.events().stream().map(Event::id).collect(Collectors.toSet()).equals(Set.of("mon","wed")),"event ids changed");
            ok(f.model.occurrences(MONDAY.plusDays(2)).get(0).canceled(),"cancellation lost");
            ok(f.model.event("mon").note().contains("월 메모")&&f.model.event("mon").note().contains("수 메모"),"notes discarded");
        });
        test("different-semesters-rejected-without-mutation",()->{
            Fixture f=new Fixture();Semester other=new Semester("other","2027년 2학기",MONDAY.plusMonths(6),MONDAY.plusMonths(9));f.model.putEvent(f.wednesday.withSemester(other));
            var before=f.model.events();rejects(f::merge);ok(f.model.events().equals(before)&&f.model.courseLinks().isEmpty(),"rejected merge mutated data");
        });
        test("different-course-names-rejected",()->{Fixture f=new Fixture();f.model.putEvent(event("wed","다른 과목","w2",DayOfWeek.WEDNESDAY,14,TERM,""));rejects(f::merge);});
        test("non-recurring-and-non-class-cannot-be-merged",()->{
            Fixture f=new Fixture();f.model.putEvent(new Event("one","기초통계학","w1",LocalTime.of(9,0),LocalTime.of(10,0),Category.CLASS,null,MONDAY,"","","",TERM));
            rejects(()->f.model.mergeCourses(List.of("mon","one")));f.model.putEvent(new Event("club","기초통계학","w1",LocalTime.of(9,0),LocalTime.of(10,0),Category.CLUB,DayOfWeek.FRIDAY,null,""));rejects(()->f.model.mergeCourses(List.of("mon","club")));
        });
        test("empty-single-and-missing-selection-rejected",()->{Fixture f=new Fixture();rejects(()->f.model.mergeCourses(List.of()));rejects(()->f.model.mergeCourses(List.of("mon")));rejects(()->f.model.mergeCourses(List.of("missing","mon")));});
        test("merging-one-day-expands-existing-multi-day-group",()->{
            Fixture f=new Fixture();f.model.removeEvent("mon");var days=f.service.prepare(null,"기초통계학","w1",LocalTime.of(13,0),LocalTime.of(15,0),Category.CLASS,Set.of(DayOfWeek.MONDAY,DayOfWeek.FRIDAY),"","","",TERM);f.service.apply(null,days);
            f.model.mergeCourses(List.of(days.get(0).id(),"wed"));ok(f.model.courses().size()==1&&f.model.course("wed").sessions().size()==3,"existing weekdays omitted");
        });
        test("editing-monday-keeps-wednesday-time-place-and-cancellation",()->{
            Fixture f=new Fixture();f.merge();f.model.toggleCancellation("wed",MONDAY.plusDays(2));var proposed=f.prepare("mon","통계학",14,16,Set.of(DayOfWeek.MONDAY,DayOfWeek.WEDNESDAY));f.service.apply(f.model.event("mon"),proposed);
            ok(f.model.event("mon").start().getHour()==14&&f.model.event("wed").end().getHour()==14&&f.model.event("wed").start().getHour()==13&&f.model.event("wed").buildingId().equals("w2"),"other session time or place changed");
            ok(f.model.event("wed").title().equals("통계학")&&f.model.course("wed").sessions().size()==2&&f.model.occurrences(MONDAY.plusDays(2)).get(0).canceled(),"common title, links or cancellation lost");
        });
        test("multiple-sessions-on-one-weekday-are-not-collapsed",()->{
            Fixture f=new Fixture();Event extra=new Event("extra","기초통계학","w3",LocalTime.of(16,0),LocalTime.of(17,0),Category.CLASS,DayOfWeek.MONDAY,null,"","","",TERM);f.model.putEvent(extra);f.model.mergeCourses(List.of("mon","wed","extra"));
            f.service.apply(f.model.event("mon"),f.prepare("mon","기초통계학",13,14,Set.of(DayOfWeek.MONDAY,DayOfWeek.WEDNESDAY)));
            ok(f.model.course("mon").sessions().size()==3&&f.model.event("extra").start().getHour()==16,"same-day session overwritten");
        });
        test("adding-and-removing-weekdays-maintains-course-links",()->{
            Fixture f=new Fixture();f.merge();f.service.apply(f.model.event("mon"),f.prepare("mon","기초통계학",13,15,Set.of(DayOfWeek.MONDAY,DayOfWeek.WEDNESDAY,DayOfWeek.FRIDAY)));
            ok(f.model.course("wed").sessions().size()==3,"added day not linked");f.service.apply(f.model.event("mon"),f.prepare("mon","기초통계학",13,15,Set.of(DayOfWeek.MONDAY,DayOfWeek.FRIDAY)));
            ok(f.model.event("wed")==null&&f.model.course("mon").sessions().size()==2&&!f.model.courseLinks().containsKey("wed"),"removed day link remains");
        });
        test("delete-removes-entire-linked-course-only",()->{
            Fixture f=new Fixture();f.model.putEvent(event("other","운영체제","w1",DayOfWeek.FRIDAY,14,TERM,""));f.merge();f.service.delete(f.monday);ok(f.model.events().size()==1&&f.model.event("other")!=null&&f.model.courseLinks().isEmpty(),"delete scope incorrect");
        });
        test("unlink-preserves-all-events-times-and-notes",()->{Fixture f=new Fixture();f.merge();var before=f.model.events();f.model.unlinkCourse("wed");ok(f.model.events().equals(before)&&f.model.courses().size()==2&&f.model.courseLinks().isEmpty(),"unlink changed schedules");});
        test("semester-edit-and-delete-keep-shared-course-identity",()->{
            Fixture f=new Fixture();String id=f.merge().id();f.model.putSemester(new Semester(TERM.id(),"수정 학기",TERM.start(),TERM.end()));f.model.removeSemester(TERM.id());ok(f.model.course("mon").id().equals(id)&&f.model.course("wed").semester()==null,"semester operation split course");
        });
        test("version-five-xml-restores-course-times-and-cancellation",()->{
            Fixture f=new Fixture();Course course=f.merge();f.model.toggleCancellation("wed",MONDAY.plusDays(2));Path file=Files.createTempFile(output,"course-",".xml");PlannerStore.save(file,f.model);PlannerModel restored=PlannerStore.load(file);
            ok(Files.readString(file).contains("version=\"5\"")&&restored.course("mon").id().equals(course.id())&&restored.course("wed").sessions().size()==2,"course XML lost");ok(restored.event("wed").end().getHour()==14&&restored.occurrences(MONDAY.plusDays(2)).get(0).canceled(),"session details lost");
        });
        test("old-version-four-still-loads-without-automatic-merge",()->{
            Fixture f=new Fixture();Path file=Files.createTempFile(output,"old-course-",".xml");PlannerStore.save(file,f.model);Files.writeString(file,Files.readString(file).replace("version=\"5\"","version=\"4\""));PlannerModel restored=PlannerStore.load(file);ok(restored.courses().size()==2&&restored.courseLinks().isEmpty(),"old schedules incorrectly merged");
        });
        test("shared-export-and-repeat-import-keep-one-course",()->{
            Fixture f=new Fixture();f.merge();Path file=Files.createTempFile(output,"shared-course-",".xml");PlannerStore.saveSharedSchedule(file,f.model);PlannerModel incoming=PlannerStore.load(file),target=new PlannerModel();target.mergeFrom(incoming);String id=target.course("mon").id();target.mergeFrom(incoming);
            ok(target.events().size()==2&&target.courses().size()==1&&target.course("wed").id().equals(id),"repeat import duplicates or splits course");
        });
        test("shared-import-remaps-colliding-event-ids-and-cancellations",()->{
            Fixture f=new Fixture();f.merge();f.model.toggleCancellation("wed",MONDAY.plusDays(2));PlannerModel target=new PlannerModel();Event local=event("mon","내 수업","w1",DayOfWeek.MONDAY,14,TERM,"");target.putEvent(local);target.mergeFrom(f.model);target.mergeFrom(f.model);
            ok(target.event("mon").title().equals("내 수업")&&target.events().size()==3,"local event overwritten or import duplicated");Course imported=target.courses().stream().filter(c->c.title().equals("기초통계학")).findFirst().orElseThrow();ok(imported.sessions().size()==2&&target.occurrences(MONDAY.plusDays(2)).get(0).canceled(),"mapped course or cancellation lost");
        });
        test("profile-schedule-retains-linked-course",()->{
            Fixture f=new Fixture();f.merge();Path file=Files.createTempFile(output,"profile-course-",".xml");PlannerStore.saveProfileSchedule(file,new PlannerStore.NamedSchedule("내 시간표",f.model));ok(PlannerStore.loadProfileSchedule(file).model().course("wed").sessions().size()==2,"profile links missing");
        });
        test("invalid-restored-links-do-not-replace-existing-links",()->{
            Fixture f=new Fixture();f.merge();var before=f.model.courseLinks();rejects(()->f.model.restoreCourseLinks(Map.of("missing","bad")));ok(f.model.courseLinks().equals(before),"invalid links partially applied");
        });
        test("malformed-xml-course-reference-and-duplicate-are-rejected",()->{
            Path file=Files.createTempFile(output,"bad-course-",".xml");
            for(String links:List.of("<link eventId='missing' courseId='c'/>","<link eventId='missing' courseId='c'/><link eventId='missing' courseId='d'/>")){
                Files.writeString(file,"<campus-planner version='5'><course-links>"+links+"</course-links></campus-planner>");try{PlannerStore.load(file);throw new AssertionError("bad XML accepted");}catch(IOException expected){ }
            }
        });
        test("course-rename-after-merge-keeps-semester-materials",()->{
            Fixture f=new Fixture();Path home=Files.createTempDirectory(output,"course-files-");FolderService files=new FolderService(home.resolve("materials"));CourseCatalog catalog=new CourseCatalog(map,f.model);CourseFolderSync sync=new CourseFolderSync(files,catalog,f.model);sync.sync();Path old=files.getRoot().resolve(catalog.relativeCoursePath(f.monday));Files.writeString(old.resolve("notes.txt"),"keep");f.merge();sync.sync();
            f.service.apply(f.model.event("mon"),f.prepare("mon","통계학",13,15,Set.of(DayOfWeek.MONDAY,DayOfWeek.WEDNESDAY)));sync.sync();Path updated=files.getRoot().resolve(catalog.relativeCoursePath(f.model.event("wed")));ok(Files.readString(updated.resolve("notes.txt")).equals("keep")&&!Files.exists(old),"renamed materials lost or split");
        });
        System.out.println("COURSE INTEGRATION RESULT: "+passed+" passed, "+failed+" failed");if(failed>0)System.exit(1);
    }
}
