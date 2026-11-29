package campus.folder;

import campus.model.PlannerModel;
import campus.model.PlannerModel.Event;
import java.io.*;
import java.nio.channels.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.regex.Pattern;

/** 건물별 이전 자료를 학기/과목으로 복사한다. 원본과 기존 목적 파일을 덮어쓰지 않는다. */
public final class LegacyMaterialsMigration {
    private final FolderService destination;
    private final CourseCatalog catalog;
    private final PlannerModel model;
    private final Map<String,Path> sources;
    private final Path state;

    public LegacyMaterialsMigration(FolderService destination,CourseCatalog catalog,PlannerModel model,Map<String,Path> sources){
        this.destination=destination;this.catalog=catalog;this.model=model;this.sources=new LinkedHashMap<>(sources);
        state=destination.getRoot().getParent().resolve(".folder-materials-migrations.properties");
    }

    public boolean migrate()throws IOException{
        Properties completed=read(state);boolean changed=false;
        for(var entry:sources.entrySet()){
            Path root=entry.getValue().toAbsolutePath().normalize();
            if(completed.containsKey(entry.getKey())||!Files.exists(root,LinkOption.NOFOLLOW_LINKS))continue;
            if(!Files.isDirectory(root,LinkOption.NOFOLLOW_LINKS)||Files.isSymbolicLink(root))
                throw new IOException("이전 자료 경로를 확인해 주세요: "+root);
            // Windows의 짧은 경로(JUNSU_~1)도 같은 실제 폴더로 판정한다.
            root=root.toRealPath();
            if(Files.isSameFile(root.getParent(),destination.getRoot().getParent())) migrateRoot(root);
            else{
                Path lockFile=root.getParent().resolve(".folder.lock");
                if(Files.isSymbolicLink(lockFile))throw new IOException("이전 자료 잠금 파일이 링크입니다.");
                try(FileChannel channel=FileChannel.open(lockFile,StandardOpenOption.CREATE,StandardOpenOption.WRITE)){
                    FileLock lock;
                    try{lock=channel.tryLock();}catch(OverlappingFileLockException ex){throw new IOException("이전 자료함을 종료해 주세요.",ex);}
                    if(lock==null)throw new IOException("이전 자료함을 종료해 주세요.");
                    try(lock){migrateRoot(root);}
                }
            }
            completed.setProperty(entry.getKey(),"done");
            Path temporary=Files.createTempFile(state.getParent(),"materials-migration-",".tmp");
            try{
                try(OutputStream out=Files.newOutputStream(temporary)){completed.store(out,"Completed materials migrations");}
                Files.move(temporary,state,StandardCopyOption.REPLACE_EXISTING);
            }finally{Files.deleteIfExists(temporary);}
            changed=true;
        }
        return changed;
    }

    private static Properties read(Path file)throws IOException{
        Properties properties=new Properties();
        if(Files.isSymbolicLink(file))throw new IOException("자료 연결 파일이 링크입니다: "+file);
        if(Files.exists(file))try(InputStream in=Files.newInputStream(file)){properties.load(in);}
        return properties;
    }

    private void migrateRoot(Path root)throws IOException{
        FolderService source=new FolderService(root);
        Properties links=read(root.getParent().resolve(".folder-course-links.properties"));
        Map<Path,Set<Path>> courses=new LinkedHashMap<>();
        for(Event event:model.events()){
            if(event.category()!=PlannerModel.Category.CLASS)continue;
            Set<Path> candidates=new LinkedHashSet<>();
            String indexed=links.getProperty(event.id());
            if(indexed==null) indexed=links.stringPropertyNames().stream().filter(id->group(id).equals(event.recurringGroup()))
                    .sorted().map(links::getProperty).findFirst().orElse(null);
            if(indexed!=null)candidates.add(source.checked(root.resolve(indexed)));
            List<String> buildings=new ArrayList<>();buildings.add(CourseCatalog.key(event.buildingId()));
            try{buildings.add(catalog.storageKey(event.buildingId()));}catch(IllegalArgumentException ignored){ }
            for(String building:buildings){
                Path base=source.checked(root.resolve(building));String name=CourseCatalog.folderName(event.title());
                Path flat=base.resolve(name);
                if(!Files.isDirectory(flat.resolve(name))||!isSemesterFolder(name))candidates.add(flat);
                candidates.add(base.resolve(CourseCatalog.semesterFolder(event.semester())).resolve(name));
                if(event.semester()!=null&&event.semester().legacyFolderName()!=null)
                    candidates.add(base.resolve(event.semester().legacyFolderName()).resolve(name));
            }
            Path target=destination.checked(destination.getRoot().resolve(catalog.relativeCoursePath(event)));
            for(Path candidate:candidates)if(Files.isDirectory(candidate,LinkOption.NOFOLLOW_LINKS))
                courses.computeIfAbsent(source.checked(candidate),key->new LinkedHashSet<>()).add(target);
        }
        Map<Path,List<Path>> copied=new LinkedHashMap<>();
        for(var course:courses.entrySet())for(Path target:course.getValue())copy(source,course.getKey(),target,Set.of(),copied);
        try(var buildings=Files.list(root)){
            for(Path building:buildings.toList()){
                source.checked(building);
                if(!Files.isDirectory(building,LinkOption.NOFOLLOW_LINKS)){
                    copy(source,building,unassigned().resolve("이전 자료").resolve(building.getFileName()),courses.keySet(),copied);continue;
                }
                try(var children=Files.list(building)){
                    for(Path child:children.toList()){
                        Path target;
                        if(Files.isDirectory(child,LinkOption.NOFOLLOW_LINKS))target=isSemesterFolder(child.getFileName().toString())
                                ?destination.getRoot().resolve(semesterName(child.getFileName().toString())):unassigned().resolve(child.getFileName());
                        else target=unassigned().resolve("이전 자료").resolve(child.getFileName());
                        copy(source,child,target,courses.keySet(),copied);
                    }
                }
                if(Files.isDirectory(root.getParent().resolve(".folder-recent"))){
                    for(Path recent:new RecentFiles(source,building).list())for(Path target:copied.getOrDefault(recent,List.of())){
                        Path semester=destination.getRoot().resolve(destination.getRoot().relativize(target).getName(0));
                        new RecentFiles(destination,semester).record(target);
                    }
                }
            }
        }
    }

    private Path unassigned(){return destination.getRoot().resolve(CourseCatalog.semesterFolder(null));}
    private static String group(String id){return id.startsWith("tt:")&&id.lastIndexOf(':')>3?id.substring(3,id.lastIndexOf(':')):id;}
    private boolean isSemesterFolder(String name){
        return name.equals("학기 미지정")||name.matches("[0-9]{1,4}-(1학기|2학기|여름방학|겨울방학)")
                ||model.semesters().stream().anyMatch(term->name.equals(CourseCatalog.semesterFolder(term))||name.equals(term.legacyFolderName()));
    }
    private String semesterName(String name){return model.semesters().stream()
            .filter(term->name.equals(term.legacyFolderName())).map(CourseCatalog::semesterFolder).findFirst().orElse(name);}

    private void copy(FolderService source,Path from,Path to,Set<Path> skip,Map<Path,List<Path>> copied)throws IOException{
        if(skip.stream().anyMatch(from::startsWith))return;
        source.checked(from);destination.checked(to);
        if(Files.isSymbolicLink(from)||!from.toRealPath().startsWith(source.getRoot()))throw new IOException("자료 링크는 복사할 수 없습니다: "+from);
        if(Files.isDirectory(from,LinkOption.NOFOLLOW_LINKS)){
            Files.walkFileTree(from,new SimpleFileVisitor<>(){
                @Override public FileVisitResult preVisitDirectory(Path path,BasicFileAttributes attrs)throws IOException{
                    if(skip.stream().anyMatch(path::startsWith))return FileVisitResult.SKIP_SUBTREE;
                    source.checked(path);if(!path.toRealPath().startsWith(source.getRoot()))throw new IOException("자료 경로가 벗어났습니다.");
                    Path target=destination.checked(to.resolve(from.relativize(path)));Files.createDirectories(target);return FileVisitResult.CONTINUE;
                }
                @Override public FileVisitResult visitFile(Path path,BasicFileAttributes attrs)throws IOException{
                    copyFile(source,path,to.resolve(from.relativize(path)),copied);return FileVisitResult.CONTINUE;
                }
            });
        }else copyFile(source,from,to,copied);
    }

    private void copyFile(FolderService source,Path from,Path to,Map<Path,List<Path>> copied)throws IOException{
        source.checked(from);destination.checked(to);
        if(!Files.isRegularFile(from,LinkOption.NOFOLLOW_LINKS)||!from.toRealPath().startsWith(source.getRoot()))
            throw new IOException("일반 자료 파일만 복사할 수 있습니다: "+from);
        Files.createDirectories(to.getParent());
        String name=to.getFileName().toString();int dot=name.lastIndexOf('.');
        String stem=dot>0?name.substring(0,dot):name,extension=dot>0?name.substring(dot):"";
        Pattern aliases=Pattern.compile(Pattern.quote(stem)+" [(][1-9][0-9]*[)]"+Pattern.quote(extension),Pattern.CASE_INSENSITIVE|Pattern.UNICODE_CASE);
        Path existing=null;
        try(var files=Files.list(to.getParent())){
            for(Path file:files.toList())if((file.getFileName().toString().equalsIgnoreCase(name)||aliases.matcher(file.getFileName().toString()).matches())
                    &&Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)&&Files.mismatch(from,destination.checked(file))==-1){existing=file;break;}
        }
        if(existing!=null)to=existing;
        else {if(Files.exists(to))to=destination.available(to.getParent(),name);Files.copy(from,to);}
        copied.computeIfAbsent(from,key->new ArrayList<>()).add(to);
    }
}
