package campus.materials;

import campus.folder.FolderModule;
import campus.folder.CourseCatalog;
import campus.map.CampusMap;
import campus.model.PlannerModel;
import campus.model.Semester;
import campus.ui.Theme;
import java.awt.*;
import java.awt.event.*;
import java.util.HashSet;
import java.nio.file.Path;
import javax.swing.*;

/** 과목 목록. 실제 파일 관리와 저장 위치는 기존 자료함 모듈에 맡긴다. */
public final class CourseMaterialsPanel extends JPanel {
    private final PlannerModel model;
    private final FolderModule folders;
    private final JPanel courses=Theme.transparent(new GridLayout(0,2,12,12));
    private final JLabel title=Theme.heading("과목 자료",17);
    private final JComboBox<Object> semester = new JComboBox<>();
    private boolean updating;
    public CourseMaterialsPanel(PlannerModel model,CampusMap map,FolderModule folders) {
        super(new BorderLayout(0,12));setOpaque(false);
        this.model=model;this.folders=folders;
        JPanel header=Theme.transparent(new BorderLayout(8,0));
        header.add(title,BorderLayout.CENTER);
        semester.setName("materials-semester");
        semester.getAccessibleContext().setAccessibleName("자료 학기 선택");
        semester.setFont(Theme.font(12,Font.PLAIN));semester.setBackground(Color.WHITE);
        semester.setPreferredSize(new Dimension(200,28));
        semester.addActionListener(e->{if(!updating)refresh();});
        JPanel tools=Theme.transparent(new BorderLayout(8,0));
        tools.add(Theme.choiceField(semester,"calendar",null),BorderLayout.CENTER);
        JButton files=Theme.quietButton("파일함","folder",()->folders.openMaterialsRoot(this));
        files.setName("materials-files");files.setBorder(BorderFactory.createEmptyBorder(4,8,4,8));
        files.setToolTipText("학기별 전체 자료 폴더 보기");tools.add(files,BorderLayout.EAST);
        header.add(tools,BorderLayout.EAST);
        add(header,BorderLayout.NORTH);
        JPanel top=Theme.transparent(new BorderLayout());top.add(courses,BorderLayout.NORTH);
        add(Theme.scroll(top),BorderLayout.CENTER);
    }
    public void refresh() {
        Object selected=semester.getSelectedItem();
        updating=true;
        try {
            semester.removeAllItems();semester.addItem("전체 학기");semester.addItem("학기 미지정");
            model.semesters().forEach(semester::addItem);
            Object choice=selected instanceof Semester term?model.semester(term.id()):selected;
            semester.setSelectedItem(choice==null?"전체 학기":choice);
        } finally {updating=false;}
        Object filter=semester.getSelectedItem();
        courses.removeAll();
        var seen=new HashSet<Path>();
        for(var event:model.events()) {
            if(!event.recurring()||event.category()!=PlannerModel.Category.CLASS
                    ||filter instanceof Semester term && (event.semester()==null||!event.semester().id().equals(term.id()))
                    ||"학기 미지정".equals(filter)&&event.semester()!=null
                    ||!seen.add(Path.of(CourseCatalog.semesterFolder(event.semester()),CourseCatalog.folderName(event.title()))))continue;
            JButton card=Theme.button("<html>"+Theme.html(event.title())+"<br><small>"+
                    Theme.html(event.semester()==null?"학기 미지정":event.semester().name())+"</small></html>",false,()->{});
            card.setPreferredSize(new Dimension(180,88));
            TransferHandler drop=new CourseFileTransferHandler(()->!folders.isBusy(),
                    files->folders.moveIntoCourse(card,event,files));
            card.setTransferHandler(drop);
            card.setToolTipText("더블클릭하여 자료함 열기 · 파일을 끌어 놓으면 과목 폴더로 이동");
            card.addMouseListener(new MouseAdapter(){public void mouseClicked(MouseEvent e){
                if(SwingUtilities.isLeftMouseButton(e)&&e.getClickCount()==2)folders.openCourse(card,event);
            }});
            card.getInputMap().put(KeyStroke.getKeyStroke("ENTER"),"openCourse");
            card.getActionMap().put("openCourse",new AbstractAction(){public void actionPerformed(ActionEvent e){folders.openCourse(card,event);}});
            JPanel tile=Theme.transparent(new BorderLayout(0,4));
            tile.add(card,BorderLayout.CENTER);
            JButton openDirectory=Theme.button("원본 디렉터리 열기",false,()->folders.openCourseDirectory(card,event));
            openDirectory.setTransferHandler(drop);tile.setTransferHandler(drop);
            tile.add(openDirectory,BorderLayout.SOUTH);
            courses.add(tile);
        }
        if(courses.getComponentCount()==0)courses.add(Theme.label("등록된 수업이 없습니다.",13,Theme.MUTED));
        revalidate();repaint();
    }
}
