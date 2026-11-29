package campus.folder;

import campus.model.PlannerModel;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;

/** 일정 ID와 학기/과목 위치를 기록한다. 강의 장소가 바뀌어도 자료 위치는 유지된다. */
public final class CourseFolderSync {
    public record SyncResult(boolean locationsChanged,boolean emptyFoldersRemoved) {
        public boolean changed(){return locationsChanged||emptyFoldersRemoved;}
    }
    private final FolderService service;
    private final CourseCatalog catalog;
    private final PlannerModel model;
    private final Path state;
    private final LegacyMaterialsMigration migration;
    private Properties previous=new Properties();

    public CourseFolderSync(FolderService service,CourseCatalog catalog,PlannerModel model)throws IOException {
        this(service,catalog,model,service.getRoot().getFileName().toString().equals("materials")
                ?Map.of("buildings",service.getRoot().getParent().resolve("buildings")):Map.of());
    }
    public CourseFolderSync(FolderService service,CourseCatalog catalog,PlannerModel model,Map<String,Path> legacyRoots)throws IOException {
        this.service=service;this.catalog=catalog;this.model=model;
        state=service.getRoot().getParent().resolve(".folder-material-links.properties");
        migration=new LegacyMaterialsMigration(service,catalog,model,legacyRoots);
        if(Files.exists(state))try(InputStream in=Files.newInputStream(state)){previous.load(in);}
    }

    private Properties current() {
        Properties result=new Properties();
        for(var event:model.events())if(event.category()==PlannerModel.Category.CLASS)
            result.setProperty(event.id(),catalog.relativeCoursePath(event).toString());
        return result;
    }
    public boolean sync()throws IOException {
        return synchronize().changed();
    }

    public SyncResult synchronize()throws IOException {
        boolean migrated=migration.migrate();
        Properties next=current();
        boolean changed=!next.equals(previous);
        Set<Path> activeFolders = new HashSet<>();
        for (Object value : next.values()) activeFolders.add(service.getRoot().resolve(value.toString()));
        Map<String,Set<String>> transfers=new TreeMap<>();
        for(String id:next.stringPropertyNames()) {
            String old=previous.getProperty(id),target=next.getProperty(id);
            if(old==null) {
                String group=groupId(id);
                old=previous.stringPropertyNames().stream().filter(key->groupId(key).equals(group))
                        .sorted().map(previous::getProperty).findFirst().orElse(null);
            }
            if(old!=null&&!old.equals(target))transfers.computeIfAbsent(old,k->new TreeSet<>()).add(target);
        }
        // 여러 일정이 같은 자료 폴더를 사용하면 한 번만 합친다.
        // 같은 학기·과목 폴더를 쓰는 다른 수업이 남으면 원본을 보존한다.
        for(var transfer:transfers.entrySet()) {
            Path from=service.checked(service.getRoot().resolve(transfer.getKey()));
            List<String> targets=new ArrayList<>(transfer.getValue());
            Path relative = Path.of(transfer.getKey());
            boolean retain = activeFolders.contains(from);
            for (int i = 0; i < targets.size(); i++) {
                Path to = service.checked(service.getRoot().resolve(targets.get(i)));
                Path targetRelative = Path.of(targets.get(i));
                boolean semesterChanged = relative.getNameCount() != targetRelative.getNameCount()
                        || !relative.getName(0).equals(targetRelative.getName(0));
                boolean copy = semesterChanged || retain || i < targets.size() - 1;
                if (Files.exists(from)) merge(from, to, copy, semesterChanged);
            }
        }
        for (Path path : activeFolders) Files.createDirectories(service.checked(path));
        boolean cleaned = removeUnlinkedEmptyFolders(activeFolders);
        if (!changed && Files.isRegularFile(state)) return new SyncResult(migrated,cleaned);
        Path temporary=Files.createTempFile(state.getParent(),"course-links-",".tmp");
        try {
            try(OutputStream out=Files.newOutputStream(temporary)){next.store(out,"Course folder locations");}
            Files.move(temporary,state,StandardCopyOption.REPLACE_EXISTING);
            previous=next;
        } finally {Files.deleteIfExists(temporary);}
        return new SyncResult(changed||migrated,cleaned);
    }
    private boolean removeUnlinkedEmptyFolders(Set<Path> activeFolders) throws IOException {
        boolean cleaned = false;
        try (var semesters = Files.newDirectoryStream(service.getRoot())) {
            for (Path semester : semesters) {
                if (!Files.isDirectory(semester, LinkOption.NOFOLLOW_LINKS)) continue;
                service.checked(semester);
                try (var courses = Files.newDirectoryStream(semester)) {
                    for (Path course : courses) {
                        if (!activeFolders.contains(course) && Files.isDirectory(course, LinkOption.NOFOLLOW_LINKS)) {
                            cleaned |= EmptyFolderCleanup.removeIfEmpty(service.checked(course));
                        }
                    }
                }
                cleaned |= EmptyFolderCleanup.removeIfEmpty(semester);
            }
        } catch (DirectoryIteratorException ex) {
            throw ex.getCause();
        }
        return cleaned;
    }

    private static String groupId(String id) {
        return id.startsWith("tt:")&&id.lastIndexOf(':')>3?id.substring(3,id.lastIndexOf(':')):id;
    }
    private void merge(Path from,Path to,boolean copy,boolean deduplicate)throws IOException {
        service.checked(from);
        service.checked(to);
        if(from.equals(to))return;
        if(to.startsWith(from)||from.startsWith(to))throw new IOException("자료 폴더를 자기 하위 경로로 옮길 수 없습니다: "+from);
        if(Files.isSymbolicLink(from)||Files.isSymbolicLink(to))throw new IOException("링크 폴더는 병합할 수 없습니다.");
        if(Files.isDirectory(from)) {
            if(Files.exists(to)&&!Files.isDirectory(to))throw new IOException("과목 폴더 위치에 파일이 있습니다: "+to);
            Files.createDirectories(to);
            try(var children=Files.list(from)) {
                for(Path child:children.toList())merge(child,to.resolve(child.getFileName()),copy,deduplicate);
            }
            if (!copy && !EmptyFolderCleanup.removeIfEmpty(from)) {
                throw new DirectoryNotEmptyException(from.toString());
            }
        } else {
            Files.createDirectories(to.getParent());
            if (deduplicate && Files.exists(to) && alreadyCopied(from, to)) return;
            if(Files.exists(to))to=service.available(to.getParent(),to.getFileName().toString());
            if(copy)Files.copy(from,to);else Files.move(from,to);
        }
    }

    private static boolean alreadyCopied(Path from, Path to) throws IOException {
        String name = to.getFileName().toString();
        int dot = name.lastIndexOf('.');
        String stem = dot > 0 ? name.substring(0, dot) : name;
        String extension = dot > 0 ? name.substring(dot) : "";
        var alternate = Pattern.compile(Pattern.quote(stem)
                + " [(][1-9][0-9]*[)]" + Pattern.quote(extension),
                Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        try (var siblings = Files.list(to.getParent())) {
            for (Path candidate : siblings.filter(p -> Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS)
                    && (p.getFileName().toString().equalsIgnoreCase(name)
                    || alternate.matcher(p.getFileName().toString()).matches())).toList()) {
                if (Files.mismatch(from, candidate) == -1) return true;
            }
        }
        return false;
    }
}
