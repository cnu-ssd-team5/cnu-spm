package campus.folder;
import campus.map.CampusMap;
import campus.model.PlannerModel;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.io.IOException;

/** 학기와 과목을 자료 위치로 사용하고 지도 건물은 수업을 찾는 데만 사용한다. */
public final class CourseCatalog {
    private final CampusMap map;
    private final PlannerModel model;
    private final Map<String,String> storageKeys=new HashMap<>();
    public CourseCatalog(CampusMap map, PlannerModel model) {
        this.map=map; this.model=model;
        Map<String,Integer> counts=new HashMap<>();
        map.buildings().forEach(b->counts.merge(safeBuildingName(map.originalName(b.id())).toLowerCase(Locale.ROOT),1,Integer::sum));
        map.buildings().forEach(b->{
            String name=safeBuildingName(map.originalName(b.id()));
            storageKeys.put(b.id(), b.id().startsWith("pin:") ? "핀 ("+b.id().replace(':','_')+")" : counts.get(name.toLowerCase(Locale.ROOT))>1?name+" ("+b.id().replace(':','_')+")":name);
        });
    }
    public static String key(String id) {
        return "b-"+Base64.getUrlEncoder().withoutPadding().encodeToString(id.getBytes(StandardCharsets.UTF_8));
    }
    public String storageKey(String id) {
        String name=storageKeys.get(id);
        if(name==null) {
            CampusMap.Building building=map.building(id);
            if(building==null)throw new IllegalArgumentException("Unknown building: "+id);
            name=id.startsWith("pin:") ? "핀 ("+id.replace(':','_')+")" : safeBuildingName(map.originalName(id))+" ("+id.replace(':','_')+")";
            storageKeys.put(id,name);
        }
        return name;
    }
    private static String safeBuildingName(String name) {
        String value=name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").strip().replaceAll("[. ]+$", "");
        if(value.length()>100)value=value.substring(0,100);
        try { return FolderService.validName(value); }
        catch(IllegalArgumentException e) { return "건물_"+value; }
    }
    private boolean belongs(String id,String value) { return key(id).equals(value)||storageKey(id).equals(value); }
    public String displayName(String key) {
        String semester=model.semesters().stream().filter(term->semesterFolder(term).equals(key))
                .map(campus.model.Semester::name).findFirst().orElse(null);
        if(semester!=null)return semester;
        return map.buildings().stream().filter(b->belongs(b.id(),key)).map(CampusMap.Building::name).findFirst().orElse(key);
    }
    /** 학기 폴더에 연결된 과목 목록. 빈 폴더 정리와 탐색의 기준이다. */
    public List<String> names(String key) {
        return model.events().stream().filter(e->e.category()==PlannerModel.Category.CLASS
                &&semesterFolder(e.semester()).equals(key)).map(e->folderName(e.title())).distinct().sorted().toList();
    }
    public List<String> coursesInBuilding(String key) {
        return model.events().stream().filter(e->e.category()==PlannerModel.Category.CLASS
                &&map.building(e.buildingId())!=null&&belongs(e.buildingId(),key))
                .map(e->relativeCoursePath(e).toString()).distinct().sorted().toList();
    }
    public Path relativeCoursePath(PlannerModel.Event event) {
        PlannerModel.Event current = model.event(event.id());
        if (current != null) event = current;
        return Path.of(semesterFolder(event.semester()),folderName(event.title()));
    }
    public static String semesterFolder(campus.model.Semester semester) {
        return semester==null?"학기 미지정":folderName(semester.name());
    }
    public Path prepareCourse(FolderService service,PlannerModel.Event event)throws IOException {
        Path folder=service.checked(service.getRoot().resolve(relativeCoursePath(event)));
        Files.createDirectories(folder);
        return folder;
    }
    public static String folderName(String title) {
        String value=title.strip();
        try { if(value.length()>100)throw new IllegalArgumentException(); return FolderService.validName(value); }
        catch(IllegalArgumentException e) {
            return "course-"+UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8));
        }
    }
    public Path prepare(FolderService service,String key)throws IOException {
        for(String course:coursesInBuilding(key))Files.createDirectories(service.checked(service.getRoot().resolve(course)));
        return service.getRoot();
    }
    public Path initial(Path building) {
        List<String> courses=names(building.getFileName().toString());
        return courses.size()==1 && Files.isDirectory(building.resolve(courses.get(0)))?building.resolve(courses.get(0)):building;
    }
}
