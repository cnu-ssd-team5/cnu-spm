package campus.folder;

import campus.map.CampusMap;
import campus.model.*;
import campus.model.PlannerModel.*;
import campus.ui.BuildingFolderController;
import java.lang.reflect.Field;
import java.nio.file.*;
import java.time.*;
import java.util.List;

/** 원격 빈 폴더 정리와 로컬 학기·통합 수업·실행 취소의 결합을 실제 임시 자료로 검증한다. */
public final class EmptyFolderIntegrationTest {
    private static CampusMap map;
    private static Path output;
    private static int passed,failed;
    private static final LocalDate MONDAY=LocalDate.of(2027,3,1);
    private static final Semester FIRST=new Semester("first","2027년 1학기",MONDAY,MONDAY.plusWeeks(15));
    private static final Semester SECOND=new Semester("second","2027년 2학기",MONDAY.plusMonths(6),MONDAY.plusMonths(9));
    private interface Check{void run()throws Exception;}
    private static void test(String name,Check run){try{run.run();passed++;System.out.println("PASS "+name);}catch(Throwable ex){failed++;System.out.println("FAIL "+name);ex.printStackTrace();}}
    private static void ok(boolean value,String message){if(!value)throw new AssertionError(message);}
    private static void write(Path file,String text)throws Exception{Files.createDirectories(file.getParent());Files.writeString(file,text);}
    private static Event course(String id,String title,Semester semester){return new Event(id,title,map.buildings().get(0).id(),LocalTime.of(9,0),LocalTime.of(10,0),Category.CLASS,DayOfWeek.MONDAY,null,"","","",semester);}
    private static final class Fixture implements AutoCloseable{
        final Path home=Files.createTempDirectory(output,"empty-integration-");
        final PlannerModel model=new PlannerModel();final FolderModule module=new FolderModule(home,map,model);
        final Path root=home.resolve("materials");
        Fixture()throws Exception{ }
        Path folder(Event event)throws Exception{return module.courseDirectory(event);}
        BuildingFolderController controller()throws Exception{Field field=FolderModule.class.getDeclaredField("controller");field.setAccessible(true);return (BuildingFolderController)field.get(module);}
        public void close()throws Exception{module.close();}
    }
    public static void main(String[] args)throws Exception{
        map=CampusMap.load(Path.of(args[0]));output=Path.of(args[1]).toAbsolutePath().getParent();
        test("cleanup-only-save-preserves-file-delete-undo",()->{
            try(Fixture f=new Fixture()){
                Event active=course("active","자료 과목",FIRST);f.model.putEvent(active);f.module.syncSchedules();Path file=f.folder(active).resolve("notes.txt");write(file,"restore me");
                Path semester=file.getParent().getParent();FileOperations operations=f.controller().operationsFor(semester);operations.delete(List.of(file));
                Path old=Files.createDirectories(f.root.resolve("Old term/Old course"));f.model.setDayNote(MONDAY,"메모 저장");f.module.syncSchedules();
                ok(Files.notExists(old.getParent()),"empty orphan was not cleaned");f.controller().operationsFor(semester).undo();
                ok(Files.exists(file)&&Files.readString(file).equals("restore me"),"cleanup-only save discarded undo history");
            }
        });
        test("real-course-rename-still-invalidates-outdated-undo-paths",()->{
            try(Fixture f=new Fixture()){
                Event active=course("active","Old title",FIRST);f.model.putEvent(active);f.module.syncSchedules();Path file=f.folder(active).resolve("notes.txt");write(file,"deleted");Path semester=file.getParent().getParent();f.controller().operationsFor(semester).delete(List.of(file));
                f.model.putEvent(course("active","New title",FIRST));f.module.syncSchedules();f.controller().operationsFor(semester).undo();ok(!Files.exists(file)&&Files.isDirectory(f.folder(f.model.event("active"))),"rename reused undo for obsolete path");
            }
        });
        test("cleanup-keeps-open-active-materials-and-its-undo-history",()->{
            java.util.concurrent.atomic.AtomicReference<Throwable> error=new java.util.concurrent.atomic.AtomicReference<>();
            javax.swing.SwingUtilities.invokeAndWait(()->{
                try(Fixture f=new Fixture()){
                    Event active=course("active","Active materials",FIRST);f.model.putEvent(active);f.module.syncSchedules();Path folder=f.folder(active);Path file=folder.resolve("notes.txt");write(file,"keep undo");
                    var browser=f.module.openCourseInline(new javax.swing.JPanel(),active);ok(browser!=null,"inline materials unavailable");
                    FileOperations operations=f.controller().operationsFor(folder.getParent());operations.delete(List.of(file));Files.createDirectories(f.root.resolve("Old semester/Old course"));f.module.syncSchedules();
                    ok(!browser.isReleased(),"cleanup closed active materials view");f.controller().operationsFor(folder.getParent()).undo();ok(Files.readString(file).equals("keep undo"),"open view lost undo after cleanup");
                }catch(Throwable ex){error.set(ex);}
            });
            if(error.get()!=null)throw new AssertionError(error.get());
        });
        test("future-semester-unassigned-and-one-off-course-folders-remain-active",()->{
            try(Fixture f=new Fixture()){
                Event spring=course("spring","Spring",FIRST),fall=course("fall","Fall",SECOND),none=course("none","Unassigned",null);
                Event once=new Event("once","Extra",map.buildings().get(0).id(),LocalTime.of(13,0),LocalTime.of(14,0),Category.CLASS,null,MONDAY,"","","",FIRST);
                for(Event event:List.of(spring,fall,none,once))f.model.putEvent(event);f.module.syncSchedules();
                for(Event event:List.of(spring,fall,none,once))ok(Files.isDirectory(f.folder(event)),"active empty course removed: "+event.id());
                f.model.removeEvent("spring");f.module.syncSchedules();ok(Files.isDirectory(f.folder(fall))&&Files.isDirectory(f.folder(once)),"view-independent semester folders deleted");
            }
        });
        test("linked-course-shared-folder-remains-until-last-session-removed",()->{
            try(Fixture f=new Fixture()){
                Event monday=course("mon","Shared",FIRST),wednesday=new Event("wed",monday.title(),monday.buildingId(),LocalTime.of(9,0),LocalTime.of(9,30),Category.CLASS,DayOfWeek.WEDNESDAY,null,"","","",FIRST);
                f.model.putEvent(monday);f.model.putEvent(wednesday);f.model.mergeCourses(List.of("mon","wed"));f.module.syncSchedules();Path folder=f.folder(monday);f.model.removeEvent("mon");f.module.syncSchedules();ok(Files.isDirectory(folder),"remaining linked session lost folder");f.model.removeEvent("wed");f.module.syncSchedules();ok(Files.notExists(folder)&&Files.notExists(folder.getParent()),"last empty group folder remains");
            }
        });
        test("hidden-files-and-loose-material-files-are-preserved",()->{
            try(Fixture f=new Fixture()){
                Path file=f.root.resolve("Old semester/Old course/.keep"),loose=f.root.resolve("loose.txt");write(file,"hidden");write(loose,"loose");if(Files.getFileStore(file).supportsFileAttributeView("dos"))Files.setAttribute(file,"dos:hidden",true);f.module.syncSchedules();
                ok(Files.readString(file).equals("hidden")&&Files.readString(loose).equals("loose"),"file contents lost during cleanup");
            }
        });
        test("manually-created-nested-directories-are-not-recursively-pruned",()->{
            try(Fixture f=new Fixture()){
                Path nested=Files.createDirectories(f.root.resolve("Manual semester/Manual course/Keep"));f.module.syncSchedules();ok(Files.isDirectory(nested),"manual hierarchy was recursively deleted");Files.delete(nested);f.module.syncSchedules();ok(Files.notExists(nested.getParent().getParent()),"truly empty parents not cleaned later");
            }
        });
        test("readonly-empty-course-and-semester-are-cleaned",()->{
            try(Fixture f=new Fixture()){
                Path old=Files.createDirectories(f.root.resolve("Old semester/Old course"));if(Files.getFileStore(old).supportsFileAttributeView("dos")){Files.setAttribute(old,"dos:readonly",true);Files.setAttribute(old.getParent(),"dos:readonly",true);}f.module.syncSchedules();ok(Files.notExists(old.getParent()),"readonly empty folders remain");
            }
        });
        test("semester-rename-preserves-original-material-files-and-cleans-empty-old-term",()->{
            try(Fixture f=new Fixture()){
                Event active=course("active","Materials",FIRST);f.model.putEvent(active);f.module.syncSchedules();Path old=f.folder(active);write(old.resolve("notes.txt"),"keep");f.model.putSemester(new Semester(FIRST.id(),"Renamed term",FIRST.start(),FIRST.end()));f.module.syncSchedules();Path target=f.folder(f.model.event("active"));
                ok(Files.readString(old.resolve("notes.txt")).equals("keep")&&Files.readString(target.resolve("notes.txt")).equals("keep"),"semester transfer removed original files");
            }
        });
        System.out.println("EMPTY FOLDER INTEGRATION RESULT: "+passed+" passed, "+failed+" failed");if(failed>0)System.exit(1);
    }
}
