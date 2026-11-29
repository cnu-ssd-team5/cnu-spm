package campus.timetable;

import campus.map.CampusMap;
import campus.model.*;
import campus.model.PlannerModel.Event;
import campus.ui.Theme;
import java.awt.*;
import java.time.format.TextStyle;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import javax.swing.*;

/** 기존 요일별 수업을 공통 과목으로 연결한다. 시간·장소·일정 ID는 유지한다. */
public final class CourseMergeDialog extends JDialog {
    private final PlannerModel model;
    private final CampusMap map;
    private final BooleanSupplier persist;
    private final Semester semester;
    private final DefaultListModel<Course> entries=new DefaultListModel<>();
    private final JList<Course> courses=new JList<>(entries);
    private final JTextArea details=new JTextArea();
    private final JLabel status=Theme.label(" ",12,Theme.WARNING);
    private final JButton merge=Theme.button("선택한 수업 통합",true,this::merge);
    private final JButton unlink=Theme.button("통합 해제",false,this::unlink);
    private boolean pending;

    public CourseMergeDialog(Window owner,PlannerModel model,CampusMap map,BooleanSupplier persist,Semester semester){
        super(owner,"시간표 통합",ModalityType.APPLICATION_MODAL);
        this.model=model;this.map=map;this.persist=persist;this.semester=semester;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        JPanel content=new JPanel(new BorderLayout(0,16));content.setBackground(Color.WHITE);
        content.setBorder(BorderFactory.createEmptyBorder(16,16,16,16));
        JPanel heading=Theme.transparent(new BorderLayout(0,8));
        heading.add(Theme.heading("같은 과목의 수업 시간 연결",18),BorderLayout.NORTH);
        heading.add(Theme.label("과목명과 학기가 같은 수업을 Ctrl 또는 Shift로 여러 개 선택하세요. 요일별 시간과 장소는 유지됩니다.",12,Theme.MUTED),BorderLayout.CENTER);
        content.add(heading,BorderLayout.NORTH);
        courses.setName("course-merge-list");courses.setFont(Theme.font(13,Font.PLAIN));
        courses.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        courses.setCellRenderer(new DefaultListCellRenderer(){
            @Override public Component getListCellRendererComponent(JList<?> list,Object value,int index,boolean selected,boolean focus){
                Course course=(Course)value;
                String term=course.semester()==null?"학기 미지정":course.semester().name();
                String times=String.join(" · ",course.sessions().stream().map(CourseMergeDialog::timeLabel).toList());
                super.getListCellRendererComponent(list,"<html><b>"+Theme.html(course.title())+"</b> · "+Theme.html(term)
                        +(course.linked()?" · 통합됨":"")+"<br><small>"+Theme.html(times)+"</small></html>",index,selected,focus);
                setBorder(BorderFactory.createEmptyBorder(8,8,8,8));return this;
            }
        });
        courses.addListSelectionListener(e->{if(!e.getValueIsAdjusting())selectionChanged();});
        JPanel body=Theme.transparent(new BorderLayout(0,8));body.add(Theme.scroll(courses),BorderLayout.CENTER);
        details.setName("course-merge-details");details.setEditable(false);details.setFont(Theme.font(12,Font.PLAIN));
        details.setForeground(Theme.MUTED);details.setLineWrap(true);details.setWrapStyleWord(true);
        details.setBorder(BorderFactory.createEmptyBorder(8,8,8,8));
        JScrollPane preview=Theme.scroll(details);preview.setPreferredSize(new Dimension(0,112));body.add(preview,BorderLayout.SOUTH);
        content.add(body,BorderLayout.CENTER);
        JPanel footer=Theme.transparent(new BorderLayout(0,8));status.setName("course-merge-status");footer.add(status,BorderLayout.NORTH);
        JPanel actions=Theme.transparent(new FlowLayout(FlowLayout.RIGHT,8,0));
        merge.setName("course-merge-save");unlink.setName("course-merge-unlink");
        actions.add(unlink);actions.add(merge);actions.add(Theme.button("닫기",false,this::dispose));footer.add(actions,BorderLayout.SOUTH);
        content.add(footer,BorderLayout.SOUTH);setContentPane(content);
        getRootPane().setDefaultButton(merge);
        getRootPane().registerKeyboardAction(e->dispose(),KeyStroke.getKeyStroke("ESCAPE"),JComponent.WHEN_IN_FOCUSED_WINDOW);
        setSize(760,560);setMinimumSize(new Dimension(640,480));setLocationRelativeTo(owner);reload(null);
    }

    private static String timeLabel(Event event){return event.weekday().getDisplayName(TextStyle.SHORT,Locale.KOREAN)
            +" "+TimePicker.display(event.start())+"–"+TimePicker.display(event.end());}

    private void reload(String selected){
        entries.clear();model.courses().stream().filter(course->semester==null||semester.equals(course.semester())).forEach(entries::addElement);
        for(int i=0;i<entries.size();i++)if(entries.get(i).id().equals(selected)){courses.setSelectedIndex(i);break;}
        selectionChanged();
    }

    private void selectionChanged(){
        var selected=courses.getSelectedValuesList();
        merge.setEnabled(pending||selected.size()>1);unlink.setEnabled(!pending&&selected.size()==1&&selected.get(0).linked());
        details.setText(selected.isEmpty()?"통합할 수업을 선택하면 각 요일의 시간과 장소가 표시됩니다.":String.join("\n",selected.stream()
                .flatMap(course->course.sessions().stream()).map(event->{
                    var building=map.building(event.buildingId());String place=building==null?event.customPlace():building.name();
                    return event.title()+" · "+timeLabel(event)+(place.isBlank()?"":" · "+place);
                }).toList()));details.setCaretPosition(0);
    }

    private void merge(){
        try{
            String selected=null;
            if(!pending){
                var ids=courses.getSelectedValuesList().stream().flatMap(course->course.sessions().stream()).map(Event::id).toList();
                selected=model.mergeCourses(ids).id();
            }
            save(selected,"수업을 한 과목으로 통합했습니다.");
        }catch(IllegalArgumentException ex){status.setForeground(Theme.WARNING);status.setText(ex.getMessage());}
    }

    private void unlink(){
        Course course=courses.getSelectedValue();if(course==null||!course.linked())return;
        model.unlinkCourse(course.sessions().get(0).id());save(null,"통합을 해제했습니다. 수업 시간과 자료는 유지됩니다.");
    }

    private void save(String selected,String success){
        pending=!persist.getAsBoolean();merge.setText(pending?"저장 다시 시도":"선택한 수업 통합");
        reload(selected);status.setForeground(pending?Theme.WARNING:Theme.MUTED);
        status.setText(pending?"변경 내용이 앱에 남아 있습니다. 저장을 다시 시도해 주세요.":success);
    }
}
