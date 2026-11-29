package campus.folder;

import campus.map.CampusMap;
import campus.model.*;
import campus.model.PlannerModel.*;
import java.io.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;

/** 학기별 자료 경로와 기존 파일 보존을 실제 임시 파일로 확인한다. */
public final class SemesterFolderTest {
    private static int passed,failed;
    private static CampusMap map;
    private static String building,otherBuilding;
    private static Path root;
    private static final Semester FIRST=new Semester("first","2027년 1학기",LocalDate.of(2027,3,1),LocalDate.of(2027,6,30));
    private static final Semester SECOND=new Semester("second","2027년 2학기",LocalDate.of(2027,9,1),LocalDate.of(2027,12,31));
    private interface Check {void run()throws Exception;}
    private static void test(String name,Check run){try{run.run();passed++;System.out.println("PASS "+name);}catch(Throwable ex){failed++;System.out.println("FAIL "+name);ex.printStackTrace();}}
    private static void ok(boolean actual,String message){if(!actual)throw new AssertionError(message);}
    private static Event course(String id,String title,Semester semester){return new Event(id,title,building,LocalTime.of(9,0),LocalTime.of(10,0),Category.CLASS,DayOfWeek.MONDAY,null,"","","",semester);}
    private static void write(Path path,String text)throws Exception{Files.createDirectories(path.getParent());Files.writeString(path,text);}
    private static final class Fixture {
        final Path home=Files.createTempDirectory(root,"semester-folder-");
        final PlannerModel model=new PlannerModel();
        final FolderService files=new FolderService(home.resolve("materials"));
        final CourseCatalog catalog=new CourseCatalog(map,model);
        CourseFolderSync sync=new CourseFolderSync(files,catalog,model);
        Fixture()throws Exception{model.putSemester(FIRST);model.putSemester(SECOND);}
        Path path(Event event){return files.getRoot().resolve(catalog.relativeCoursePath(event));}
        Path flat(Event event){return home.resolve("buildings").resolve(catalog.storageKey(event.buildingId())).resolve(CourseCatalog.folderName(event.title()));}
    }
    public static void main(String[] args)throws Exception {
        map=CampusMap.load(Path.of(args[0]));building=map.buildings().get(0).id();otherBuilding=map.buildings().get(1).id();
        root=Path.of(args[1]).toAbsolutePath().getParent();
        test("semester-course-path-and-independent-same-title",()->{
            Fixture f=new Fixture();Event a=course("a","Algorithms",FIRST),b=course("b","Algorithms",SECOND);f.model.putEvent(a);f.model.putEvent(b);f.sync.sync();
            ok(!f.path(a).equals(f.path(b))&&f.catalog.relativeCoursePath(a).getNameCount()==2,"semester paths mixed");
            write(f.path(a).resolve("notes.txt"),"spring");write(f.path(b).resolve("notes.txt"),"fall");
            ok(Files.readString(f.path(a).resolve("notes.txt")).equals("spring"),"term contents mixed");
            ok(f.catalog.coursesInBuilding(f.catalog.storageKey(building)).size()==2,"drop target list collapsed semesters");
        });
        test("multiple-days-in-same-semester-share-course-folder",()->{
            Fixture f=new Fixture();Event a=course("tt:g:MONDAY","Algorithms",FIRST);Event b=new Event("tt:g:WEDNESDAY",a.title(),building,a.start(),a.end(),Category.CLASS,DayOfWeek.WEDNESDAY,null,"","","",FIRST);f.model.putEvent(a);f.model.putEvent(b);f.sync.sync();
            ok(f.path(a).equals(f.path(b)),"weekday folder duplicated");
        });
        test("unassigned-course-is-grouped-under-unassigned-folder",()->{
            Fixture f=new Fixture();Event a=course("a","Unassigned",null);f.model.putEvent(a);f.sync.sync();ok(f.path(a).getParent().getFileName().toString().equals("학기 미지정"),"unassigned folder missing");
        });
        test("flat-unindexed-course-is-copied-with-original-retained",()->{
            Fixture f=new Fixture();Event a=course("a","Math",null);f.model.putEvent(a);Path old=f.flat(a).resolve("chapter/notes.txt");write(old,"keep");
            f.sync.sync();ok(Files.readString(f.path(a).resolve("chapter/notes.txt")).equals("keep")&&Files.readString(old).equals("keep"),"flat migration loses files");
            f.sync=new CourseFolderSync(f.files,f.catalog,f.model);f.sync.sync();
            try(var children=Files.list(f.path(a).resolve("chapter"))){ok(children.count()==1,"migration repeated");}
        });
        test("flat-course-with-same-named-child-folder-is-migrated",()->{
            Fixture f=new Fixture();Event a=course("a","Math",null);f.model.putEvent(a);write(f.flat(a).resolve("Math/chapter.txt"),"nested");write(f.flat(a).resolve("notes.txt"),"root");f.sync.sync();
            ok(Files.readString(f.path(a).resolve("Math/chapter.txt")).equals("nested")&&Files.readString(f.path(a).resolve("notes.txt")).equals("root"),"nested course mistaken for term container");
        });
        test("indexed-flat-course-is-split-without-overwriting-files",()->{
            Fixture f=new Fixture();Event a=course("a","Math",FIRST),b=course("b","Math",SECOND);f.model.putEvent(a);f.model.putEvent(b);Path old=f.flat(a);write(old.resolve("notes.txt"),"old");write(f.path(a).resolve("notes.txt"),"new");
            Properties previous=new Properties();previous.setProperty("a",f.home.resolve("buildings").relativize(old).toString());previous.setProperty("b",f.home.resolve("buildings").relativize(old).toString());try(OutputStream out=Files.newOutputStream(f.home.resolve(".folder-course-links.properties"))){previous.store(out,"");}
            f.sync=new CourseFolderSync(f.files,f.catalog,f.model);f.sync.sync();
            ok(Files.readString(f.path(a).resolve("notes.txt")).equals("new")&&Files.readString(f.path(a).resolve("notes (1).txt")).equals("old"),"collision overwrite");
            ok(Files.readString(f.path(b).resolve("notes.txt")).equals("old")&&Files.exists(old.resolve("notes.txt")),"shared flat data lost");
        });
        test("legacy-term-recovery-does-not-mix-other-semesters",()->{
            Fixture f=new Fixture();Semester legacy=Semester.legacy("2026-fall");Event a=course("a","Math",legacy);f.model.putEvent(a);
            Path base=f.flat(a).getParent();write(base.resolve("2026-2학기/Math/notes.txt"),"fall");write(base.resolve("2026-1학기/Math/notes.txt"),"spring");f.sync.sync();
            ok(Files.readString(f.path(a).resolve("notes.txt")).equals("fall"),"wrong legacy semester recovered");
            try(var files=Files.list(f.path(a))){ok(files.count()==1,"other semester mixed in");}
        });
        test("semester-rename-relinks-data-and-preserves-original",()->{
            Fixture f=new Fixture();Event a=course("a","Math",FIRST);f.model.putEvent(a);f.sync.sync();Path old=f.path(a);write(old.resolve("notes.txt"),"keep");
            f.model.putSemester(new Semester(FIRST.id(),"Renamed semester",FIRST.start(),FIRST.end()));f.sync.sync();
            ok(!f.path(a).equals(old)&&Files.readString(f.path(a).resolve("notes.txt")).equals("keep")&&Files.exists(old.resolve("notes.txt")),"semester rename loses files");
            f.sync=new CourseFolderSync(f.files,f.catalog,f.model);f.sync.sync();try(var files=Files.list(f.path(a))){ok(files.count()==1,"rename duplicated data");}
        });
        test("semester-delete-unassigns-course-and-retains-both-sets-of-files",()->{
            Fixture f=new Fixture();Event a=course("a","Math",FIRST),b=course("b","Math",null);f.model.putEvent(a);f.model.putEvent(b);f.sync.sync();Path old=f.path(a);write(old.resolve("notes.txt"),"term");write(f.path(b).resolve("notes.txt"),"unassigned");
            f.model.removeSemester(FIRST.id());f.sync.sync();
            ok(Files.exists(old.resolve("notes.txt"))&&Files.readString(f.path(a).resolve("notes.txt")).equals("unassigned")&&Files.readString(f.path(a).resolve("notes (1).txt")).equals("term"),"delete overwrites materials");
        });
        test("semester-and-course-path-traversal-is-contained",()->{
            Fixture f=new Fixture();Semester term=new Semester("odd","../bad:semester",FIRST.start(),FIRST.end());Event a=course("a","../bad:course",term);f.model.putEvent(a);f.sync.sync();
            ok(f.path(a).normalize().startsWith(f.files.getRoot())&&f.catalog.relativeCoursePath(a).getNameCount()==2,"path escaped materials root");
        });
        test("course-named-like-semester-migrates-without-recursive-copy",()->{
            Fixture f=new Fixture();Event a=course("a",FIRST.name(),FIRST);f.model.putEvent(a);Path old=f.flat(a);write(old.resolve("notes.txt"),"keep");f.sync.sync();
            ok(Files.readString(f.path(a).resolve("notes.txt")).equals("keep")&&Files.exists(old.resolve("notes.txt")),"nested path migration lost files");
            f.sync=new CourseFolderSync(f.files,f.catalog,f.model);f.sync.sync();try(var files=Files.walk(f.path(a))){ok(files.count()==2,"recursive target copy");}
        });
        test("xml-restart-keeps-semester-material-path",()->{
            Fixture f=new Fixture();Event a=course("a","Math",FIRST);f.model.putEvent(a);f.sync.sync();Path state=f.home.resolve("planner.xml");PlannerStore.save(state,f.model);PlannerModel restored=PlannerStore.load(state);CourseCatalog catalog=new CourseCatalog(map,restored);
            ok(catalog.relativeCoursePath(restored.event("a")).equals(f.catalog.relativeCoursePath(a)),"restart changes folder");
        });
        System.out.println("SEMESTER FOLDER RESULT: "+passed+" passed, "+failed+" failed");if(failed>0)System.exit(1);
    }
}
