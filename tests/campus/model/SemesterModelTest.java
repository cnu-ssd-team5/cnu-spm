package campus.model;

import campus.model.PlannerModel.*;
import campus.timetable.TimetableService;
import campus.map.CampusMap;
import campus.map.RouteService;
import campus.places.PlaceService;
import java.nio.file.*;
import java.time.*;
import java.util.*;

/** 사용자 학기의 기간, 저장, 예외, 가져오기 회귀 검사. */
public final class SemesterModelTest {
    private static int passed, failed;
    private static Path temporary;
    private static final LocalDate MONDAY = LocalDate.of(2027,3,1);
    private static final Semester SPRING = new Semester("spring", "2027년 1학기", MONDAY, MONDAY.plusWeeks(15));
    private static final Semester FALL = new Semester("fall", "2027년 2학기", LocalDate.of(2027,9,1), LocalDate.of(2027,12,20));
    private interface Check { void run() throws Exception; }
    private static void test(String name, Check run) {
        try { run.run(); passed++; System.out.println("PASS "+name); }
        catch(Throwable ex) { failed++; System.out.println("FAIL "+name); ex.printStackTrace(); }
    }
    private static void ok(boolean actual,String message) { if(!actual)throw new AssertionError(message); }
    private static void rejects(Check run) throws Exception {
        boolean rejected=false;try{run.run();}catch(IllegalArgumentException ex){rejected=true;}
        ok(rejected,"invalid value accepted");
    }
    private static Event event(String id, Semester term) {
        return new Event(id,"Algorithms","w1",LocalTime.of(9,0),LocalTime.of(10,0),Category.CLASS,
                DayOfWeek.MONDAY,null,"memo","","",term);
    }
    private static PlannerModel model() { PlannerModel m=new PlannerModel();m.putSemester(SPRING);m.putSemester(FALL);return m; }
    private static PlannerModel roundtrip(PlannerModel model,String name)throws Exception {
        Path file=temporary.resolve(name+".xml");PlannerStore.save(file,model);return PlannerStore.load(file);
    }

    public static void main(String[] args)throws Exception {
        temporary=Files.createTempDirectory(Path.of(args[1]).toAbsolutePath().getParent(),"semester-model-");
        test("custom-period-includes-both-boundaries",()->{
            PlannerModel m=model();m.putEvent(event("a",SPRING));
            ok(m.occurrences(SPRING.start()).size()==1&&m.occurrences(SPRING.end()).size()==1,"boundaries excluded");
            ok(m.occurrences(MONDAY.minusWeeks(1)).isEmpty()&&m.occurrences(SPRING.end().plusWeeks(1)).isEmpty(),"outside term visible");
        });
        test("blank-and-reversed-semester-rejected",()->{
            rejects(()->new Semester("s"," ",MONDAY,MONDAY));
            rejects(()->new Semester("s","name",MONDAY,MONDAY.minusDays(1)));
            rejects(()->new Semester("s","학기 미지정",MONDAY,MONDAY));
        });
        test("duplicate-semester-name-rejected-without-overwrite",()->{
            PlannerModel m=model();m.putEvent(event("a",SPRING));
            rejects(()->m.putSemester(new Semester("spring",FALL.name(),MONDAY,MONDAY)));
            ok(m.semester("spring").equals(SPRING)&&m.event("a").semester().equals(SPRING),"partial change");
        });
        test("class-only-semester-with-one-off-date-preserved",()->{
            rejects(()->new Event("a","meeting","w1",LocalTime.of(9,0),LocalTime.of(10,0),Category.OTHER,DayOfWeek.MONDAY,null,"","","",SPRING));
            PlannerModel m=model();Event once=new Event("once","extra class","w1",LocalTime.of(9,0),LocalTime.of(10,0),Category.CLASS,null,MONDAY.minusWeeks(2),"","","",SPRING);m.putEvent(once);
            ok(m.occurrences(once.date()).size()==1,"one-off exact date changed");
        });
        test("unassigned-legacy-events-remain-unbounded",()->{
            PlannerModel m=model();m.putEvent(event("a",null));
            ok(m.occurrences(MONDAY.plusWeeks(100)).size()==1,"legacy event silently assigned");
        });
        test("bulk-assignment-only-affects-unassigned-recurring-classes",()->{
            PlannerModel m=model();m.putEvent(event("a",null));m.putEvent(event("b",FALL));
            m.putEvent(new Event("c","meeting","w1",LocalTime.of(10,0),LocalTime.of(11,0),Category.OTHER,DayOfWeek.MONDAY,null,""));
            ok(m.unassignedClasses()==1,"wrong unassigned count");m.assignUnassignedClasses(SPRING);
            ok(m.event("a").semester().equals(SPRING)&&m.event("b").semester().equals(FALL)&&m.event("c").semester()==null,"bulk assignment overreached");
        });
        test("different-semesters-do-not-falsely-conflict",()->{
            PlannerModel m=model();m.putEvent(event("a",SPRING));ok(m.conflicts(event("b",FALL)).isEmpty(),"non-overlap conflict");
            ok(m.conflicts(event("c",null)).size()==1,"unbounded conflict lost");
        });
        test("overlapping-semesters-conflict-only-on-actual-weekday",()->{
            PlannerModel m=model();m.putEvent(event("a",SPRING));
            Semester mid=new Semester("mid","overlap",MONDAY.plusDays(2),MONDAY.plusDays(3));
            ok(m.conflicts(event("b",mid)).isEmpty(),"Wednesday-Thursday span creates Monday conflict");
            mid=new Semester("mid","overlap",MONDAY,MONDAY);ok(m.conflicts(event("b",mid)).size()==1,"Monday conflict lost");
            m.toggleCancellation("a",MONDAY);ok(m.conflicts(event("b",mid)).isEmpty(),"canceled only occurrence conflicts");
        });
        test("semester-edit-rebinds-all-courses-keeps-cancellation",()->{
            PlannerModel m=model();m.putEvent(event("a",SPRING));m.toggleCancellation("a",MONDAY);
            Semester changed=new Semester("spring","custom name",MONDAY,MONDAY.plusWeeks(2));m.putSemester(changed);
            ok(m.event("a").semester().equals(changed)&&m.occurrences(MONDAY).get(0).canceled(),"edit loses binding or exception");
        });
        test("shorten-save-extend-restores-outside-term-cancellation",()->{
            PlannerModel m=model();m.putEvent(event("a",SPRING));LocalDate canceled=MONDAY.plusWeeks(10);m.toggleCancellation("a",canceled);
            m.putSemester(new Semester("spring",SPRING.name(),MONDAY,MONDAY.plusWeeks(2)));
            m=roundtrip(m,"shortened");ok(m.occurrences(canceled).isEmpty(),"shortened term ignored");m.putSemester(SPRING);
            ok(m.occurrences(canceled).get(0).canceled(),"exception removed by storage");
        });
        test("delete-semester-unassigns-without-deleting-state",()->{
            PlannerModel m=model();m.putEvent(event("a",SPRING));m.toggleCancellation("a",MONDAY);m.setDayNote(MONDAY,"keep");
            m.removeSemester(SPRING.id());ok(m.semester(SPRING.id())==null&&m.events().size()==1&&m.event("a").semester()==null,"course deleted");
            ok(m.occurrences(MONDAY).get(0).canceled()&&m.dayNote(MONDAY).equals("keep"),"state deleted");
        });
        test("version-four-roundtrip-keeps-unused-definitions-and-binding",()->{
            PlannerModel m=model();m.putEvent(event("a",SPRING));PlannerModel restored=roundtrip(m,"all");
            ok(restored.semesters().equals(m.semesters())&&restored.events().equals(m.events()),"roundtrip differs");
        });
        test("version-three-no-semester-preserves-unbounded-event",()->{
            Path file=temporary.resolve("old.xml");Files.writeString(file,"<campus-planner version='3'><events><event id='a' title='old' buildingId='w1' start='09:00' end='10:00' category='CLASS' weekday='MONDAY'/></events></campus-planner>");
            PlannerModel m=PlannerStore.load(file);ok(m.semesters().isEmpty()&&m.occurrences(MONDAY.plusWeeks(100)).size()==1,"old state migrated destructively");
        });
        test("legacy-fixed-semester-reference-restored",()->{
            Path file=temporary.resolve("legacy.xml");Files.writeString(file,"<campus-planner version='3'><events><event id='a' title='old' buildingId='w1' start='09:00' end='10:00' category='CLASS' weekday='MONDAY' semester='2026-fall'/></events></campus-planner>");
            PlannerModel m=PlannerStore.load(file);ok(m.event("a").semester().equals(Semester.legacy("2026-fall")),"legacy term lost");
        });
        test("unknown-version-four-semester-ref-is-reported",()->{
            Path file=temporary.resolve("unknown.xml");String xml="<campus-planner version='4'><events><event id='a' title='bad' buildingId='w1' start='09:00' end='10:00' category='CLASS' weekday='MONDAY' semester='missing'/></events></campus-planner>";Files.writeString(file,xml);
            boolean rejected=false;try{PlannerStore.load(file);}catch(java.io.IOException ex){rejected=true;}
            ok(rejected&&Files.readString(file).equals(xml),"unknown reference accepted or input replaced");
        });
        test("duplicate-definition-id-is-reported",()->{
            Path file=temporary.resolve("duplicate.xml");Files.writeString(file,"<campus-planner version='4'><semesters><semester id='a' name='one' start='2027-01-01' end='2027-02-01'/><semester id='a' name='two' start='2027-03-01' end='2027-04-01'/></semesters></campus-planner>");
            boolean rejected=false;try{PlannerStore.load(file);}catch(java.io.IOException ex){rejected=true;}ok(rejected,"duplicate definition accepted");
        });
        test("service-group-edit-retains-semester-and-exceptions",()->{
            PlannerModel m=model();TimetableService s=new TimetableService(m);s.weekOf(MONDAY);s.semester(SPRING);
            var proposed=s.prepare(null,"Algorithms","w1",LocalTime.of(9,0),LocalTime.of(10,0),Category.CLASS,EnumSet.of(DayOfWeek.MONDAY,DayOfWeek.WEDNESDAY),"");s.apply(null,proposed);
            Event a=m.events().stream().filter(e->e.weekday()==DayOfWeek.MONDAY).findFirst().orElseThrow();m.toggleCancellation(a.id(),MONDAY);
            var edited=s.prepare(a,"Changed","w1",LocalTime.of(9,30),LocalTime.of(10,0),Category.CLASS,EnumSet.of(DayOfWeek.MONDAY,DayOfWeek.WEDNESDAY),"");s.apply(a,edited);
            ok(m.events().size()==2&&m.events().stream().allMatch(e->SPRING.equals(e.semester()))&&m.occurrences(MONDAY).get(0).canceled(),"edit lost grouping/term/exception");
        });
        test("service-semester-default-keeps-all-dated-and-unassigned-events-visible",()->{
            PlannerModel m=model();m.putEvent(event("a",SPRING));m.putEvent(event("legacy",null));m.putEvent(new Event("personal","meet","w1",LocalTime.of(12,0),LocalTime.of(13,0),Category.OTHER,DayOfWeek.MONDAY,null,""));
            TimetableService s=new TimetableService(m);s.weekOf(MONDAY);s.semester(SPRING);
            ok(s.occurrences(DayOfWeek.MONDAY).size()==3,"default semester hid other events");s.semester(null);ok(s.occurrences(DayOfWeek.MONDAY).size()==3,"clearing registration default changed calendar");
        });
        test("spring-default-does-not-hide-fall-after-september-navigation",()->{
            PlannerModel m=model();m.putEvent(event("spring",SPRING));m.putEvent(event("fall",FALL));TimetableService s=new TimetableService(m);s.semester(SPRING);s.weekOf(MONDAY);
            ok(s.visibleEvents().stream().map(Event::id).toList().equals(List.of("spring")),"spring calendar wrong");
            s.weekOf(LocalDate.of(2027,9,6));ok(s.visibleEvents().stream().map(Event::id).toList().equals(List.of("fall")),"spring selection hides fall");
        });
        test("week-crossing-semester-start-shows-later-days-of-new-semester",()->{
            PlannerModel m=model();m.putEvent(new Event("fall-wed","Fall","w1",LocalTime.of(9,0),LocalTime.of(10,0),Category.CLASS,DayOfWeek.WEDNESDAY,null,"","","",FALL));
            TimetableService s=new TimetableService(m);s.semester(SPRING);s.weekOf(LocalDate.of(2027,8,29));
            ok(s.occurrences(DayOfWeek.SUNDAY).isEmpty()&&s.occurrences(DayOfWeek.WEDNESDAY).size()==1,"selected date outside term hid the whole week");
        });
        test("overlapping-semesters-share-one-calendar",()->{
            PlannerModel m=model();Semester extra=new Semester("extra","계절 수업",MONDAY,MONDAY.plusDays(10));m.putEvent(event("spring",SPRING));m.putEvent(event("extra",extra));TimetableService s=new TimetableService(m);s.semester(SPRING);s.weekOf(MONDAY);
            ok(s.visibleEvents().stream().map(Event::id).collect(java.util.stream.Collectors.toSet()).equals(Set.of("spring","extra")),"overlapping semesters filtered");
        });
        test("break-and-next-year-keep-only-unbounded-personal-and-unassigned-events",()->{
            PlannerModel m=model();m.putEvent(event("spring",SPRING));m.putEvent(event("fall",FALL));m.putEvent(event("unassigned",null));m.putEvent(new Event("personal","meet","w1",LocalTime.of(12,0),LocalTime.of(13,0),Category.OTHER,DayOfWeek.MONDAY,null,""));TimetableService s=new TimetableService(m);s.semester(SPRING);
            for(LocalDate date:List.of(LocalDate.of(2027,7,5),LocalDate.of(2028,1,3))){s.weekOf(date);ok(s.visibleEvents().stream().map(Event::id).collect(java.util.stream.Collectors.toSet()).equals(Set.of("unassigned","personal")),"bounded courses leaked outside their period");}
        });
        test("one-off-class-stays-on-its-date-regardless-of-semester-default",()->{
            PlannerModel m=model();LocalDate date=LocalDate.of(2027,9,6);m.putEvent(new Event("extra-class","보강","w1",LocalTime.of(9,0),LocalTime.of(10,0),Category.CLASS,null,date,"","","",SPRING));TimetableService s=new TimetableService(m);s.semester(FALL);s.weekOf(date);
            ok(s.visibleEvents().size()==1&&s.visibleEvents().get(0).id().equals("extra-class"),"one-off class filtered by academic label");s.weekOf(date.plusWeeks(1));ok(s.visibleEvents().isEmpty(),"one-off class repeated");
        });
        test("unified-calendar-survives-xml-and-viewing-does-not-mutate-schedules",()->{
            PlannerModel m=model();m.putEvent(event("spring",SPRING));m.putEvent(event("fall",FALL));m=roundtrip(m,"unified-calendar");var before=m.events();var terms=m.semesters();TimetableService s=new TimetableService(m);s.semester(SPRING);s.weekOf(LocalDate.of(2027,9,6));
            ok(s.visibleEvents().get(0).id().equals("fall")&&m.events().equals(before)&&m.semesters().equals(terms),"calendar viewing changed stored semester data");
        });
        test("shared-export-keeps-semester-definitions",()->{
            PlannerModel m=model();m.putEvent(event("a",SPRING));Path file=temporary.resolve("shared.xml");PlannerStore.saveSharedSchedule(file,m);
            PlannerModel loaded=PlannerStore.load(file);ok(loaded.event("a").semester().equals(SPRING)&&loaded.semesters().size()==2,"export loses semester");
        });
        test("profile-save-keeps-semester-definitions",()->{
            PlannerModel m=model();m.putEvent(event("a",SPRING));Path file=temporary.resolve("profile.xml");PlannerStore.saveProfileSchedule(file,new PlannerStore.NamedSchedule("profile",m));
            var loaded=PlannerStore.loadProfileSchedule(file);ok(loaded.name().equals("profile")&&loaded.model().event("a").semester().equals(SPRING),"profile loses semester");
        });
        test("import-id-collision-keeps-distinct-semester-groups-idempotently",()->{
            PlannerModel target=model();target.putEvent(event("tt:same:MONDAY",SPRING));
            PlannerModel incoming=new PlannerModel();Semester other=new Semester(SPRING.id(),"2028년 1학기",LocalDate.of(2028,3,1),LocalDate.of(2028,6,30));incoming.putEvent(event("tt:same:MONDAY",other));
            target.mergeFrom(incoming);ok(target.events().size()==2&&target.semesters().size()==3,"incoming term replaced local group");
            target.mergeFrom(incoming);ok(target.events().size()==2&&target.semesters().size()==3,"second import duplicates data");
            ok(target.event("tt:same:MONDAY").semester().equals(SPRING),"local binding changed");
        });
        test("import-name-collision-and-unused-semesters-preserved",()->{
            PlannerModel target=model();PlannerModel incoming=new PlannerModel();incoming.putSemester(new Semester("other-id",SPRING.name(),LocalDate.of(2028,3,1),LocalDate.of(2028,6,30)));
            target.mergeFrom(incoming);target.mergeFrom(incoming);ok(target.semesters().size()==3&&target.semesters().stream().map(Semester::name).distinct().count()==3,"name collision or unused term lost");
        });
        test("import-preserves-exceptions-outside-shortened-period",()->{
            PlannerModel incoming=model();incoming.putEvent(event("a",SPRING));LocalDate canceled=MONDAY.plusWeeks(10);incoming.toggleCancellation("a",canceled);
            incoming.putSemester(new Semester("spring",SPRING.name(),MONDAY,MONDAY.plusWeeks(2)));
            PlannerModel target=new PlannerModel();target.mergeFrom(incoming);target.putSemester(SPRING);ok(target.occurrences(canceled).get(0).canceled(),"import pruned retained exception");
        });
        test("automatic-place-linking-retains-semester",()->{
            CampusMap map=CampusMap.load(Path.of(args[0]));var place=map.buildings().stream()
                    .filter(PlaceService::hasName).filter(b->PlaceService.matchingPlaces(map,b.name()).size()==1).findFirst().orElseThrow();
            PlannerModel m=model();m.putEvent(new Event("linked","Course","",LocalTime.of(9,0),LocalTime.of(10,0),Category.CLASS,DayOfWeek.MONDAY,null,"","",place.name(),SPRING));
            new PlaceService(map,m,new RouteService(map)).sync();
            ok(m.event("linked").buildingId().equals(place.id())&&m.event("linked").semester().equals(SPRING),"place linking removed term");
        });
        System.out.println("SEMESTER MODEL RESULT: "+passed+" passed, "+failed+" failed");
        if(failed>0)System.exit(1);
    }
}
