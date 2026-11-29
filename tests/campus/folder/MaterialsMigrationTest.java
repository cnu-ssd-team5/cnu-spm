package campus.folder;

import campus.map.CampusMap;
import campus.model.*;
import campus.model.PlannerModel.*;
import campus.ui.BuildingFolderController;
import java.io.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;

/** 실제 임시 파일로 건물별 자료의 학기별 전환과 재시작·복구를 검증한다. */
public final class MaterialsMigrationTest {
    private static CampusMap map;
    private static String firstBuilding,secondBuilding;
    private static Path output;
    private static int passed,failed;
    private static final Semester TERM=new Semester("spring","2027년 1학기",LocalDate.of(2027,3,1),LocalDate.of(2027,6,30));
    private interface Check{void run()throws Exception;}
    private static void test(String name,Check run){try{run.run();passed++;System.out.println("PASS "+name);}catch(Throwable ex){failed++;System.out.println("FAIL "+name);ex.printStackTrace();}}
    private static void ok(boolean value,String message){if(!value)throw new AssertionError(message);}
    private static void write(Path file,String text)throws IOException{Files.createDirectories(file.getParent());Files.writeString(file,text);}
    private static Event event(String id,String place,Semester term){return new Event(id,"자료구조",place,LocalTime.of(9,0),LocalTime.of(10,0),Category.CLASS,DayOfWeek.MONDAY,null,"","","",term);}
    private static final class Fixture {
        final Path home=Files.createTempDirectory(output,"migration-");
        final PlannerModel model=new PlannerModel();
        final CourseCatalog catalog=new CourseCatalog(map,model);
        final FolderService files=new FolderService(home.resolve("materials"));
        Fixture()throws IOException{model.putSemester(TERM);}
        Path old(Event e){return home.resolve("buildings").resolve(catalog.storageKey(e.buildingId())).resolve(CourseCatalog.semesterFolder(e.semester())).resolve(CourseCatalog.folderName(e.title()));}
        Path target(Event e){return files.getRoot().resolve(catalog.relativeCoursePath(e));}
        void sync()throws IOException{new CourseFolderSync(files,catalog,model).sync();}
        void index(Event e,Path folder)throws IOException{Properties p=new Properties();p.setProperty(e.id(),home.resolve("buildings").relativize(folder).toString());try(var out=Files.newOutputStream(home.resolve(".folder-course-links.properties"))){p.store(out,"");}}
    }
    public static void main(String[] args)throws Exception{
        map=CampusMap.load(Path.of(args[0]));firstBuilding=map.buildings().get(0).id();secondBuilding=map.buildings().get(1).id();output=Path.of(args[1]).toAbsolutePath().getParent();
        test("indexed-course-migrates-and-preserves-source-and-index",()->{
            Fixture f=new Fixture();Event e=event("a",firstBuilding,TERM);f.model.putEvent(e);write(f.old(e).resolve("단원/메모.txt"),"원본");f.index(e,f.old(e));
            byte[] index=Files.readAllBytes(f.home.resolve(".folder-course-links.properties"));f.sync();
            ok(Files.readString(f.target(e).resolve("단원/메모.txt")).equals("원본")&&Files.exists(f.old(e).resolve("단원/메모.txt")),"file lost");
            ok(Arrays.equals(index,Files.readAllBytes(f.home.resolve(".folder-course-links.properties"))),"legacy index changed");
            ok(f.catalog.relativeCoursePath(e).getNameCount()==2,"building still in live path");
        });
        test("same-semester-course-merges-buildings-without-overwrite",()->{
            Fixture f=new Fixture();Event a=event("a",firstBuilding,TERM),b=event("b",secondBuilding,TERM);f.model.putEvent(a);f.model.putEvent(b);
            write(f.old(a).resolve("notes.txt"),"first");write(f.old(b).resolve("notes.txt"),"second");f.sync();
            ok(f.target(a).equals(f.target(b)),"building split folders");
            try(var paths=Files.list(f.target(a))){Set<String> contents=new HashSet<>();for(Path p:paths.toList())contents.add(Files.readString(p));ok(contents.equals(Set.of("first","second")),"collision lost data");}
        });
        test("building-change-keeps-same-directory",()->{
            Fixture f=new Fixture();Event a=event("a",firstBuilding,TERM);f.model.putEvent(a);f.sync();write(f.target(a).resolve("notes.txt"),"keep");
            f.model.putEvent(event("a",secondBuilding,TERM));f.sync();ok(Files.readString(f.target(a).resolve("notes.txt")).equals("keep"),"building move lost files");
            try(var paths=Files.walk(f.files.getRoot())){ok(paths.filter(Files::isRegularFile).count()==1,"building change duplicated data");}
        });
        test("flat-course-nested-files-and-hidden-files-are-preserved",()->{
            Fixture f=new Fixture();Event a=event("a",firstBuilding,null);f.model.putEvent(a);Path old=f.old(a).getParent().getParent().resolve(a.title());write(old.resolve("단원/.notes"),"hidden");f.sync();
            ok(Files.readString(f.target(a).resolve("단원/.notes")).equals("hidden")&&Files.exists(old.resolve("단원/.notes")),"flat files lost");
        });
        test("orphan-courses-and-loose-files-remain-browsable",()->{
            Fixture f=new Fixture();Path building=f.home.resolve("buildings/옛 건물");write(building.resolve("삭제된 과목/a.txt"),"orphan");write(building.resolve("loose.txt"),"loose");f.sync();
            ok(Files.readString(f.files.getRoot().resolve("학기 미지정/삭제된 과목/a.txt")).equals("orphan"),"orphan course lost");
            ok(Files.readString(f.files.getRoot().resolve("학기 미지정/이전 자료/loose.txt")).equals("loose"),"loose file lost");
        });
        test("historical-semesters-stay-separate-from-unassigned",()->{
            Fixture f=new Fixture();write(f.home.resolve("buildings/옛 건물/2026-2학기/자료구조/fall.txt"),"fall");f.sync();
            ok(Files.readString(f.files.getRoot().resolve("2026-2학기/자료구조/fall.txt")).equals("fall"),"old semester collapsed");
        });
        test("legacy-term-label-is-canonicalized",()->{
            Fixture f=new Fixture();Semester legacy=Semester.legacy("2026-fall");f.model.putSemester(legacy);Event a=event("a",firstBuilding,legacy);f.model.putEvent(a);
            Path old=f.home.resolve("buildings").resolve(f.catalog.storageKey(firstBuilding)).resolve("2026-2학기/자료구조/notes.txt");write(old,"keep");f.sync();
            ok(Files.readString(f.target(a).resolve("notes.txt")).equals("keep"),"legacy label not connected");
        });
        test("completed-migration-does-not-resurrect-deleted-files",()->{
            Fixture f=new Fixture();Event a=event("a",firstBuilding,TERM);f.model.putEvent(a);write(f.old(a).resolve("notes.txt"),"old");f.sync();Files.delete(f.target(a).resolve("notes.txt"));f.sync();
            ok(!Files.exists(f.target(a).resolve("notes.txt"))&&Files.exists(f.old(a).resolve("notes.txt")),"old data resurrected after user deletion");
        });
        test("interrupted-migration-retries-without-numbered-duplicates",()->{
            Fixture f=new Fixture();Event a=event("a",firstBuilding,TERM);f.model.putEvent(a);write(f.old(a).resolve("notes.txt"),"old");write(f.old(a).resolve("blocked/file.txt"),"nested");
            write(f.target(a).resolve("notes.txt"),"new");write(f.target(a).resolve("notes (1).txt"),"old");write(f.target(a).resolve("blocked"),"block");
            try{f.sync();throw new AssertionError("blocked destination accepted");}catch(IOException expected){ }
            ok(!Files.exists(f.home.resolve(".folder-materials-migrations.properties")),"incomplete migration marked done");Files.delete(f.target(a).resolve("blocked"));f.sync();
            ok(Files.readString(f.target(a).resolve("notes.txt")).equals("new")&&!Files.exists(f.target(a).resolve("notes (2).txt")),"retry duplicates or overwrites");
            ok(Files.readString(f.target(a).resolve("blocked/file.txt")).equals("nested"),"retry misses file");
        });
        test("legacy-index-cannot-escape-source-root",()->{
            Fixture f=new Fixture();Event a=event("a",firstBuilding,TERM);f.model.putEvent(a);Files.createDirectories(f.home.resolve("buildings"));write(f.home.resolve("outside/private.txt"),"keep");f.index(a,f.home.resolve("outside"));
            try{f.sync();throw new AssertionError("outside source accepted");}catch(IOException expected){ }
            ok(Files.readString(f.home.resolve("outside/private.txt")).equals("keep"),"outside file changed");
        });
        test("unknown-or-online-building-does-not-block-materials",()->{
            Fixture f=new Fixture();Event a=event("a","online",TERM);f.model.putEvent(a);f.sync();ok(Files.isDirectory(f.target(a)),"online course has no directory");
        });
        test("windows-short-temp-path-does-not-block-migration-or-relock-same-data",()->{
            Path home=Files.createTempDirectory("cnu-short-materials-");PlannerModel model=new PlannerModel();model.putSemester(TERM);Event a=event("a",firstBuilding,TERM);model.putEvent(a);
            CourseCatalog catalog=new CourseCatalog(map,model);Path old=home.resolve("buildings").resolve(catalog.storageKey(firstBuilding)).resolve(CourseCatalog.semesterFolder(TERM)).resolve("자료구조/notes.txt");write(old,"short path");
            try(FolderModule module=new FolderModule(home,map,model)){module.syncSchedules();ok(Files.readString(module.courseDirectory(a).resolve("notes.txt")).equals("short path"),"short path or same-data lock failed");}
        });
        test("recent-files-follow-new-path-and-map-course-association",()->{
            Fixture f=new Fixture();Event a=event("a",firstBuilding,TERM);f.model.putEvent(a);Path old=f.old(a).resolve("notes.txt");write(old,"recent");
            FolderService previous=new FolderService(f.home.resolve("buildings"));Path building=previous.getRoot().resolve(f.catalog.storageKey(firstBuilding));new RecentFiles(previous,building).record(old);f.sync();
            BuildingFolderController controller=new BuildingFolderController(f.files,f.catalog);
            try{ok(f.target(a).resolve("notes.txt").equals(controller.latest(f.catalog.storageKey(firstBuilding))),"map recent still points at building folder");
                ok(new RecentFiles(f.files,f.files.getRoot()).list().contains(f.target(a).resolve("notes.txt")),"global recent index missing");
                controller.previewClosed(f.files.getRoot());ok(Files.exists(f.files.getRoot()),"global browser cleaned root");
            }finally{controller.close();}
        });
        test("separate-legacy-project-is-copied-and-kept",()->{
            Fixture f=new Fixture();Event a=event("a",firstBuilding,TERM);f.model.putEvent(a);Path old=f.home.resolve("Folder/data/buildings").resolve(f.catalog.storageKey(firstBuilding)).resolve(CourseCatalog.semesterFolder(TERM)).resolve("자료구조/notes.txt");write(old,"legacy app");
            try(FolderModule module=FolderModule.openProject(f.home,map,f.model)){module.syncSchedules();ok(Files.readString(module.courseDirectory(a).resolve("notes.txt")).equals("legacy app")&&Files.exists(old),"separate project source lost");}
        });
        System.out.println("MATERIALS MIGRATION RESULT: "+passed+" passed, "+failed+" failed");if(failed>0)System.exit(1);
    }
}
