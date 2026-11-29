package campus.folder;

import campus.map.CampusMap;
import campus.map.CampusMap.Building;
import campus.model.PlannerModel;
import campus.ui.*;
import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.io.*;
import java.nio.channels.*;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** 호스트 지도는 건물 판정과 좌표 변환을 제공하고, 자료함은 파일/UI 작업을 담당한다.
 * 생성 및 UI API는 Swing EDT에서 호출한다. 저장 경로는 다른 앱과 공유하지 않는다. */
public final class FolderModule implements AutoCloseable {
    private final CampusMap map;
    private final CourseCatalog catalog;
    private final CourseFolderSync scheduleSync;
    private final Path materialsRoot;
    private final BuildingFolderController controller;
    private final FileChannel channel;
    private final FileLock lock;
    private final List<Runnable> detachments = new ArrayList<>();
    private boolean closed;
    public FolderModule(Path dataDirectory, CampusMap map, PlannerModel model) throws IOException {
        this.map = map;
        materialsRoot=dataDirectory.resolve("materials");
        catalog = new CourseCatalog(map, model);
        Files.createDirectories(dataDirectory);
        channel = FileChannel.open(dataDirectory.resolve(".folder.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        FileLock acquired;
        try { acquired = channel.tryLock(); }
        catch (IOException | RuntimeException e) { channel.close(); throw new IOException("자료함이 이미 사용 중입니다.", e); }
        if (acquired == null) { channel.close(); throw new IOException("자료함이 이미 사용 중입니다."); }
        lock = acquired;
        try {
            FolderService service = new FolderService(materialsRoot);
            scheduleSync=new CourseFolderSync(service,catalog,model);
            controller = new BuildingFolderController(service, catalog);
        } catch (IOException | RuntimeException e) { lock.release(); channel.close(); throw e; }
    }

    public static FolderModule openProject(Path project,CampusMap map,PlannerModel model)throws IOException {
        return new FolderModule(project.resolve("data"),map,model);
    }

    private String key(Building building) {
        if (closed) throw new IllegalStateException("닫힌 자료함입니다.");
        if (building == null || map.building(building.id()) == null) throw new IllegalArgumentException("지도에 없는 건물입니다.");
        return catalog.storageKey(building.id());
    }

    public String folderTooltip(Building building) {
        String name=building.name().replace("&","&amp;").replace("<","&lt;").replace(">","&gt;");
        List<String> names=catalog.coursesInBuilding(key(building));
        String items=names.isEmpty()?"수업 폴더 없음":names.stream().map(n->n.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;")).collect(java.util.stream.Collectors.joining("<br>"));
        return "<html><b>"+name+"</b><br>"+items+"</html>";
    }

    public void syncSchedules()throws IOException {
        if(isBusy())throw new IOException("파일 작업이 끝난 뒤 일정을 저장해 주세요.");
        var result=scheduleSync.synchronize();
        if(result.locationsChanged())controller.scheduleChanged();
        else if(result.emptyFoldersRemoved())controller.emptyFoldersRemoved();
    }

    public FolderBrowserPanel openCourseInline(Component owner, PlannerModel.Event event) {
        if (isBusy() || closed) return null;
        try { return controller.openInline(courseDirectory(event)); }
        catch (IOException ex) {
            JOptionPane.showMessageDialog(owner, ex.getMessage(), "과목 자료", JOptionPane.ERROR_MESSAGE);
            return null;
        }
    }
    public void closeInline() { controller.closeInline(); }

    public boolean isBusy() { return controller.isWorking(); }
    public void closePopup() { controller.closePreview(); }

    public void openCourse(JComponent anchor,PlannerModel.Event event) {
        if(isBusy()||closed)return;
        try {
            Path path=catalog.prepareCourse(new FolderService(materialsRoot),event);
            controller.showFolderPreview(anchor,path);
        } catch(IOException ex) { JOptionPane.showMessageDialog(anchor,ex.getMessage(),"과목 자료",JOptionPane.ERROR_MESSAGE); }
    }

    public Path courseDirectory(PlannerModel.Event event) throws IOException {
        if(closed)throw new IOException("닫힌 자료함입니다.");
        return catalog.prepareCourse(new FolderService(materialsRoot),event);
    }
    public void openCourseDirectory(Component owner,PlannerModel.Event event) {
        if(isBusy()||closed)return;
        try { FolderService.openDirectory(courseDirectory(event)); }
        catch(IOException ex){JOptionPane.showMessageDialog(owner,ex.getMessage(),"원본 폴더 열기",JOptionPane.ERROR_MESSAGE);}
    }

    public void moveIntoCourse(JComponent owner,PlannerModel.Event event,List<File> files) {
        if(isBusy()||closed)return;
        try {
            Path target=catalog.prepareCourse(new FolderService(materialsRoot),event);
            controller.receiveFilesInFolder(SwingUtilities.getWindowAncestor(owner),target,List.copyOf(files));
        } catch(IOException ex) { JOptionPane.showMessageDialog(owner,ex.getMessage(),"자료 이동",JOptionPane.ERROR_MESSAGE); }
    }

    public void moveInto(JComponent owner, Building building, List<File> files) {
        controller.receiveFiles(SwingUtilities.getWindowAncestor(owner), key(building), List.copyOf(files));
    }

    public void openMaterialsRoot(JComponent owner){
        if(isBusy()||closed)return;
        controller.showFolderPreview(owner,materialsRoot);
    }

    public JButton searchButton() {
        JButton button=campus.ui.Theme.button("파일 검색",false,()->{});
        button.addActionListener(e -> {
            if (isBusy() || closed) return;
            String query = JOptionPane.showInputDialog(SwingUtilities.getWindowAncestor(button), "파일·폴더 이름");
            if (query != null && !query.isBlank()) controller.searchFiles(SwingUtilities.getWindowAncestor(button), query.strip());
        });
        return button;
    }

    /** 기존 지도 선택/패닝 리스너를 유지한다. hitTest는 확대·이동이 반영된 현재 좌표를 판정해야 한다. */
    public void attach(JComponent canvas, Function<Point, Building> hitTest) {
        if (closed) throw new IllegalStateException("닫힌 자료함입니다.");
        TransferHandler previous = canvas.getTransferHandler();
        TransferHandler transfer = new TransferHandler() {
            public boolean canImport(TransferSupport s) {
                if (closed || isBusy() || !s.isDrop() || !s.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) return false;
                if (hitTest.apply(s.getDropLocation().getDropPoint()) == null || (s.getSourceDropActions() & COPY) == 0) return false;
                // 실제 파일 이동은 비동기 작업이 담당하며, 소스 앱의 추가 삭제를 방지한다.
                s.setDropAction(COPY);
                return true;
            }
            public boolean importData(TransferSupport s) {
                if (!canImport(s)) return false;
                try {
                    Object data = s.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
                    List<File> files = new ArrayList<>();
                    for (Object value : (List<?>) data) files.add((File) value);
                    Building building = hitTest.apply(s.getDropLocation().getDropPoint());
                    // 드롭 콜백 반환 후 선택 대화상자를 연다.
                    SwingUtilities.invokeLater(() -> { if (!closed) moveInto(canvas, building, files); });
                    return true;
                } catch (Exception e) { return false; }
            }
        };
        canvas.setTransferHandler(transfer);
        detachments.add(() -> {
            if (canvas.getTransferHandler() == transfer) canvas.setTransferHandler(previous);
        });
    }

    public void close() throws IOException {
        if (closed) return;
        if (isBusy()) throw new IOException("파일 작업이 끝난 뒤 닫아 주세요.");
        controller.close();
        detachments.forEach(Runnable::run);
        detachments.clear();
        closed = true;
        try { lock.release(); } finally { channel.close(); }
    }
}
