package campus.timetable;

import campus.calendar.DeadlineDialog;
import campus.map.*;
import campus.model.*;
import campus.model.PlannerModel.*;
import campus.model.PlannerModel.Event;
import campus.ui.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.lang.reflect.*;
import java.nio.file.*;
import java.time.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import javax.swing.*;

/** 학기 연결 미리보기·과제 날짜·주간 클릭·통합 편집의 실제 Swing 동작을 검증한다. */
public final class PlannerCourseUiTest {
    private static int passed,failed;
    private static CampusMap map;
    private static String building,otherBuilding;
    private static Path output;
    private static final LocalDate MONDAY=LocalDate.of(2027,3,1);
    private static final Semester TERM=new Semester("first","2027년 1학기",MONDAY,MONDAY.plusWeeks(15));
    private interface Check{void run()throws Exception;}
    private static void test(String name,Check run)throws Exception{
        AtomicReference<Throwable> error=new AtomicReference<>();SwingUtilities.invokeAndWait(()->{try{run.run();}catch(Throwable ex){error.set(ex);}});
        if(error.get()==null){passed++;System.out.println("PASS "+name);}else{failed++;System.out.println("FAIL "+name);error.get().printStackTrace();}
    }
    private static void ok(boolean value,String text){if(!value)throw new AssertionError(text);}
    private static Object field(Object object,String name)throws Exception{Field field=object.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(object);}
    private static <T> List<T> all(Container parent,Class<T> type){List<T> result=new ArrayList<>();for(Component child:parent.getComponents()){if(type.isInstance(child))result.add(type.cast(child));if(child instanceof Container container)result.addAll(all(container,type));}return result;}
    private static <T extends Component>T named(Container parent,String name,Class<T> type){return all(parent,type).stream().filter(c->name.equals(c.getName())).findFirst().orElseThrow();}
    private static Event event(String id,DayOfWeek day,int end,Semester semester){return new Event(id,"기초통계학",day==DayOfWeek.MONDAY?building:otherBuilding,LocalTime.of(13,0),LocalTime.of(end,0),Category.CLASS,day,null,"메모","","",semester);}
    private static PlannerModel model(){PlannerModel model=new PlannerModel();model.putEvent(event("mon",DayOfWeek.MONDAY,15,TERM));model.putEvent(event("wed",DayOfWeek.WEDNESDAY,14,TERM));return model;}
    private static void capture(Container content,String name)throws Exception{BufferedImage image=new BufferedImage(content.getWidth(),content.getHeight(),BufferedImage.TYPE_INT_RGB);Graphics2D g=image.createGraphics();g.setColor(Color.WHITE);g.fillRect(0,0,image.getWidth(),image.getHeight());content.printAll(g);g.dispose();ImageIO.write(image,"png",output.resolve(name).toFile());}
    private static void capture(JDialog dialog,String name)throws Exception{dialog.addNotify();dialog.validate();capture(dialog.getContentPane(),name);}
    private static DeadlineDialog deadline(Deadline original,boolean linked)throws Exception{Constructor<DeadlineDialog> constructor=DeadlineDialog.class.getDeclaredConstructor(JFrame.class,PlannerModel.class,LocalDate.class,Deadline.class,boolean.class);constructor.setAccessible(true);return constructor.newInstance(null,new PlannerModel(),MONDAY,original,linked);}
    @SuppressWarnings("unchecked") private static List<Course> choices(CourseMergeDialog dialog)throws Exception{return (List<Course>)field(dialog,"entries");}
    private static JCheckBox courseCheck(CourseMergeDialog dialog,String eventId)throws Exception{Course course=choices(dialog).stream().filter(c->c.sessions().stream().anyMatch(e->e.id().equals(eventId))).findFirst().orElseThrow();return named(dialog,"course-merge-check:"+course.id(),JCheckBox.class);}
    private static void select(CourseMergeDialog dialog,String... ids)throws Exception{for(String id:ids){JCheckBox box=courseCheck(dialog,id);if(!box.isSelected())box.doClick(0);}}
    private static void click(Component target,int x,int y,int count){target.dispatchEvent(new MouseEvent(target,MouseEvent.MOUSE_CLICKED,System.currentTimeMillis(),0,x,y,count,false,MouseEvent.BUTTON1));}
    private static Point point(WeekGrid grid,DayOfWeek day,int hour){int width=Math.max(1,(grid.getWidth()-56)/7);return new Point(56+(day.getValue()%7)*width+width/2,8+(hour-8)*72+8);}
    private static void paint(WeekGrid grid){BufferedImage image=new BufferedImage(grid.getWidth(),grid.getHeight(),BufferedImage.TYPE_INT_RGB);Graphics2D g=image.createGraphics();grid.paint(g);g.dispose();}
    public static void main(String[] args)throws Exception{
        map=CampusMap.load(Path.of(args[0]));var places=map.buildings().stream().filter(b->!b.name().isBlank()).toList();building=places.get(0).id();otherBuilding=places.get(1).id();
        output=Path.of(args[1]).toAbsolutePath().getParent().resolve("course-ui");Files.createDirectories(output);Theme.configureLookAndFeel();
        test("semester-preview-shows-only-exact-unassigned-recurring-classes",()->{
            PlannerModel model=model();model.putEvent(event("none-mon",DayOfWeek.MONDAY,15,null));model.putEvent(event("none-wed",DayOfWeek.WEDNESDAY,14,null));
            model.putEvent(new Event("once","일회성 수업",building,LocalTime.of(9,0),LocalTime.of(10,0),Category.CLASS,null,MONDAY,""));
            model.putEvent(new Event("club","동아리",building,LocalTime.of(9,0),LocalTime.of(10,0),Category.CLUB,DayOfWeek.FRIDAY,null,""));
            SemesterManagerDialog dialog=new SemesterManagerDialog(null,model,()->true,MONDAY,TERM);
            try{JList<?> list=named(dialog,"semester-unassigned-targets",JList.class);ok(list.getModel().getSize()==2,"preview includes ineligible schedules");
                String rows=list.getModel().getElementAt(0)+" "+list.getModel().getElementAt(1);ok(rows.contains("기초통계학")&&rows.contains("월 13:00–15:00")&&rows.contains("수 13:00–14:00"),"preview lacks names or individual times");
                capture(dialog,"semester-target-preview.png");named(dialog,"semester-assign-unassigned",JCheckBox.class).setSelected(true);named(dialog,"semester-save",JButton.class).doClick();
                ok(list.getModel().getSize()==0&&model.event("none-wed").semester().equals(TERM)&&model.event("once").semester()==null,"preview and actual assignment differ");
            }finally{dialog.dispose();}
        });
        test("deadline-date-is-selected-in-year-month-day-boxes",()->{
            DeadlineDialog dialog=deadline(null,true);
            try{DatePicker date=named(dialog,"deadline-date",DatePicker.class);ok(all(date,JComboBox.class).size()==3&&all(date,JTextField.class).isEmpty(),"deadline date still typed");
                all(dialog,JTextField.class).get(0).setText("통계 과제");date.setDate(LocalDate.of(2028,2,29));capture(dialog,"deadline-date-boxes.png");dialog.getRootPane().getDefaultButton().doClick();
                DeadlineDialog.Result result=(DeadlineDialog.Result)field(dialog,"result");ok(result.deadline().date().equals(LocalDate.of(2028,2,29))&&result.deadline().plannerDate().equals(MONDAY),"selected date not saved");
            }finally{dialog.dispose();}
        });
        test("deadline-boxes-still-reject-new-deadline-before-planner-date",()->{
            DeadlineDialog dialog=deadline(null,true);try{all(dialog,JTextField.class).get(0).setText("과거 과제");named(dialog,"deadline-date",DatePicker.class).setDate(MONDAY.minusDays(1));dialog.getRootPane().getDefaultButton().doClick();ok(field(dialog,"result")==null&&((JLabel)field(dialog,"error")).getText().contains("이후"),"invalid past deadline accepted");}finally{dialog.dispose();}
        });
        test("deadline-edit-keeps-completion-and-checklist-keeps-own-date",()->{
            Deadline original=new Deadline("due","완료 과제",MONDAY.plusDays(2),"기존 메모",true,MONDAY,TaskPriority.HIGH,MONDAY,true);
            DeadlineDialog dialog=deadline(original,true);try{named(dialog,"deadline-date",DatePicker.class).setDate(MONDAY.plusDays(4));dialog.getRootPane().getDefaultButton().doClick();Deadline saved=((DeadlineDialog.Result)field(dialog,"result")).deadline();ok(saved.completed()&&saved.completedOn().equals(MONDAY)&&saved.note().equals("기존 메모"),"editing date lost task data");}finally{dialog.dispose();}
            dialog=deadline(null,false);try{ok(all(dialog,DatePicker.class).isEmpty(),"checklist unexpectedly shows due date");all(dialog,JTextField.class).get(0).setText("체크리스트");dialog.getRootPane().getDefaultButton().doClick();ok(((DeadlineDialog.Result)field(dialog,"result")).deadline().date().equals(MONDAY),"checklist date changed");}finally{dialog.dispose();}
        });
        test("merge-dialog-shows-time-and-place-and-unifies-selected-courses",()->{
            PlannerModel model=model();int[] saves={0};CourseMergeDialog dialog=new CourseMergeDialog(null,model,map,()->{saves[0]++;return true;},TERM);
            try{select(dialog,"mon","wed");String preview=named(dialog,"course-merge-details",JTextArea.class).getText();ok(preview.contains("13:00–15:00")&&preview.contains("13:00–14:00")&&preview.contains(map.building(building).name()),"merge preview incomplete");
                capture(dialog,"course-merge.png");named(dialog,"course-merge-save",JButton.class).doClick();ok(saves[0]==1&&model.courses().size()==1&&model.course("wed").linked(),"merge action did not persist");
                ok(named(dialog,"course-merge-unlink",JButton.class).isEnabled(),"merged selection cannot be undone");named(dialog,"course-merge-unlink",JButton.class).doClick();ok(model.courses().size()==2&&model.events().size()==2,"unlink removed schedules");
            }finally{dialog.dispose();}
        });
        test("merge-dialog-rejects-different-names-and-filters-semesters",()->{
            PlannerModel model=model();model.putEvent(new Event("other","운영체제",building,LocalTime.of(9,0),LocalTime.of(10,0),Category.CLASS,DayOfWeek.FRIDAY,null,"","","",TERM));Semester second=new Semester("second","2학기",MONDAY.plusMonths(6),MONDAY.plusMonths(9));model.putEvent(event("fall",DayOfWeek.THURSDAY,14,second));
            CourseMergeDialog dialog=new CourseMergeDialog(null,model,map,()->{throw new AssertionError("invalid merge saved");},TERM);
            try{ok(choices(dialog).size()==3,"selected semester not respected");select(dialog,"mon");JCheckBox other=courseCheck(dialog,"other");ok(!other.isEnabled()&&other.getToolTipText().contains("과목명"),"incompatible course not disabled");other.doClick(0);ok(!other.isSelected()&&!named(dialog,"course-merge-save",JButton.class).isEnabled()&&model.courseLinks().isEmpty(),"different courses selectable");capture(dialog,"course-merge-disabled.png");}finally{dialog.dispose();}
        });
        test("unchecking-last-course-reenables-incompatible-choices",()->{
            PlannerModel model=model();model.putEvent(new Event("other","운영체제",building,LocalTime.of(9,0),LocalTime.of(10,0),Category.CLASS,DayOfWeek.FRIDAY,null,"","","",TERM));
            CourseMergeDialog dialog=new CourseMergeDialog(null,model,map,()->true,TERM);
            try{select(dialog,"mon","wed");ok(!courseCheck(dialog,"other").isEnabled(),"different subject enabled");courseCheck(dialog,"mon").doClick(0);ok(!courseCheck(dialog,"other").isEnabled(),"remaining selection ignored");courseCheck(dialog,"wed").doClick(0);ok(courseCheck(dialog,"other").isEnabled(),"last uncheck did not unlock rows");select(dialog,"other");ok(!courseCheck(dialog,"mon").isEnabled(),"new anchor not applied");named(dialog,"course-merge-clear",JButton.class).doClick();ok(all(dialog,JCheckBox.class).stream().allMatch(box->box.isEnabled()&&!box.isSelected()),"clear did not reset checks");}finally{dialog.dispose();}
        });
        test("semester-switch-isolates-courses-and-clears-selection",()->{
            PlannerModel model=model();Semester fall=new Semester("fall","2027년 2학기",MONDAY.plusMonths(6),MONDAY.plusMonths(10));model.putEvent(event("fall-mon",DayOfWeek.MONDAY,15,fall));model.putEvent(event("fall-wed",DayOfWeek.WEDNESDAY,14,fall));
            CourseMergeDialog dialog=new CourseMergeDialog(null,model,map,()->true,TERM);
            try{select(dialog,"mon","wed");JComboBox<?> filter=named(dialog,"course-merge-semester",JComboBox.class);filter.setSelectedItem(fall);ok(choices(dialog).size()==2&&choices(dialog).stream().allMatch(c->fall.equals(c.semester()))&&!named(dialog,"course-merge-save",JButton.class).isEnabled(),"mixed semesters or stale selection");select(dialog,"fall-mon","fall-wed");named(dialog,"course-merge-save",JButton.class).doClick();ok(model.course("fall-mon").linked()&&!model.course("mon").linked(),"wrong semester merged");filter.setSelectedItem(TERM);ok(choices(dialog).size()==2&&all(dialog,JCheckBox.class).stream().noneMatch(JCheckBox::isSelected),"spring state not reset");capture(dialog,"course-merge-semester.png");}finally{dialog.dispose();}
        });
        test("unassigned-and-empty-semesters-show-safe-empty-state",()->{
            PlannerModel model=model();Semester empty=new Semester("empty","빈 학기",MONDAY.plusYears(2),MONDAY.plusYears(2).plusMonths(4));model.putSemester(empty);model.putEvent(event("unassigned",DayOfWeek.THURSDAY,14,null));
            CourseMergeDialog dialog=new CourseMergeDialog(null,model,map,()->true,empty);
            try{ok(choices(dialog).isEmpty()&&!named(dialog,"course-merge-save",JButton.class).isEnabled()&&named(dialog,"course-merge-count",JLabel.class).getText().contains("없습니다"),"empty semester unsafe");named(dialog,"course-merge-semester",JComboBox.class).setSelectedItem("학기 미지정");ok(choices(dialog).size()==1&&choices(dialog).get(0).semester()==null,"unassigned mixed with terms");}finally{dialog.dispose();}
        });
        test("merge-list-shows-four-courses-and-three-at-minimum-size",()->{
            PlannerModel model=new PlannerModel();
            for(int i=0;i<8;i++)for(DayOfWeek day:List.of(DayOfWeek.MONDAY,DayOfWeek.WEDNESDAY))model.putEvent(new Event("tt:viewport-"+i+":"+day,"시연 과목 "+i,building,LocalTime.of(13,0),LocalTime.of(14,0),Category.CLASS,day,null,"","","",TERM));
            CourseMergeDialog dialog=new CourseMergeDialog(null,model,map,()->true,TERM);
            try{capture(dialog,"course-merge-four-visible.png");JScrollPane scroll=named(dialog,"course-merge-browser",JScrollPane.class);JPanel rows=named(dialog,"course-merge-list",JPanel.class);
                int count=0;for(Component row:rows.getComponents())if(row.getY()+row.getHeight()<=scroll.getViewport().getHeight())count++;
                ok(count>=4,"default list shows only "+count+" courses");dialog.setSize(dialog.getMinimumSize());dialog.validate();count=0;
                for(Component row:rows.getComponents())if(row.getY()+row.getHeight()<=scroll.getViewport().getHeight())count++;
                ok(count>=3,"minimum list shows only "+count+" courses");capture(dialog,"course-merge-minimum-list.png");
            }finally{dialog.dispose();}
        });
        test("merge-save-failure-can-be-retried-without-new-events",()->{
            PlannerModel model=model();int[] saves={0};CourseMergeDialog dialog=new CourseMergeDialog(null,model,map,()->++saves[0]>1,TERM);
            try{select(dialog,"mon","wed");JButton save=named(dialog,"course-merge-save",JButton.class);save.doClick();String id=model.course("mon").id();ok(save.isEnabled()&&save.getText().contains("다시")&&!named(dialog,"course-merge-semester",JComboBox.class).isEnabled()&&all(dialog,JCheckBox.class).stream().noneMatch(JCheckBox::isEnabled),"retry controls unsafe");save.doClick();ok(saves[0]==2&&model.events().size()==2&&model.course("wed").id().equals(id)&&named(dialog,"course-merge-semester",JComboBox.class).isEnabled(),"retry duplicated events or course");}finally{dialog.dispose();}
        });
        test("linked-event-editor-updates-one-time-slot-and-shared-title",()->{
            PlannerModel model=model();model.mergeCourses(List.of("mon","wed"));TimetablePanel panel=new TimetablePanel(map,model,()->true);panel.refresh(MONDAY);
            JDialog dialog=panel.createEditor(model.event("wed"),DayOfWeek.WEDNESDAY,LocalTime.of(13,0),LocalTime.of(14,0),null);
            try{ok(named(dialog,"event-course-summary",JLabel.class).getText().contains("2개 시간대"),"linked course behavior not described");
                all(dialog,JTextField.class).get(0).setText("기초 통계학");all(dialog,TimePicker.class).get(1).setTime(LocalTime.of(14,30));dialog.getRootPane().getDefaultButton().doClick();
                ok(model.event("wed").end().equals(LocalTime.of(14,30))&&model.event("mon").end().equals(LocalTime.of(15,0))&&model.event("mon").title().equals("기초 통계학"),"editor flattened session durations or split common metadata");
            }finally{dialog.dispose();}
        });
        test("weekly-date-header-and-grid-click-update-right-day-and-planner",()->{
            PlannerModel model=model();LocalDate tuesday=MONDAY.plusDays(1);model.setDayNote(tuesday,"화요일 메모");model.putDeadline(new Deadline("tue","화요일 과제",tuesday,"",false));
            Path home=Files.createTempDirectory(output,"weekly-");MainFrame frame=new MainFrame(map,new RouteService(map),model,home.resolve("state.xml"));
            try{Method show=MainFrame.class.getDeclaredMethod("showView",String.class);show.setAccessible(true);show.invoke(frame,"주간시간표");Method change=MainFrame.class.getDeclaredMethod("changeDate",LocalDate.class);change.setAccessible(true);change.invoke(frame,MONDAY);
                frame.setSize(1576,968);frame.addNotify();frame.validate();TimetablePanel panel=(TimetablePanel)field(frame,"timetable");WeekGrid grid=(WeekGrid)field(panel,"grid");JComponent header=(JComponent)field(grid,"dateHeader");int width=(header.getWidth()-56)/7;
                click(header,56+2*width+width/2,20,1);ok(field(frame,"selectedDate").equals(tuesday)&&field(frame,"plannerDate").equals(tuesday),"header date not synchronized");
                Object daily=field(frame,"daily"),planner=field(frame,"dailyPlanner");ok(field(daily,"date").equals(tuesday)&&field(planner,"date").equals(tuesday)&&((JTextArea)field(planner,"memo")).getText().equals("화요일 메모"),"right day or planner data stale");
                paint(grid);Point p=point(grid,DayOfWeek.WEDNESDAY,13);click(grid,p.x,p.y,1);ok(field(frame,"selectedDate").equals(MONDAY.plusDays(2))&&field(frame,"activeView").equals("주간시간표"),"event single-click opens another page or misses date");
                change.invoke(frame,MONDAY);paint(grid);AtomicReference<String> edited=new AtomicReference<>();
                javax.swing.Timer close=new javax.swing.Timer(30,e->{for(Window window:Window.getWindows())if(window instanceof JDialog dialog&&dialog.isShowing()&&dialog.getTitle().equals("일정 편집")){edited.set(all(dialog,JTextField.class).get(0).getText());dialog.dispose();}});
                close.start();try{click(grid,p.x,p.y,2);}finally{close.stop();}
                ok("기초통계학".equals(edited.get())&&field(frame,"selectedDate").equals(MONDAY.plusDays(2))&&model.events().size()==2,"date change lost the double-click event or created a new schedule");
                capture(frame.getContentPane(),"weekly-linked-dates.png");frame.setSize(1130,680);frame.validate();capture(frame.getContentPane(),"weekly-linked-minimum.png");
                JButton merge=named(frame,"timetable-merge-courses",JButton.class);ok(merge.getWidth()>80&&named(frame,"timetable-semester",JComboBox.class).getWidth()>=140,"header controls clipped");
            }finally{frame.closeMapWorkspace();frame.dispose();}
        });
        test("date-navigation-veto-cancels-edit-and-drag",()->{
            PlannerModel model=new PlannerModel();TimetableService service=new TimetableService(model);service.weekOf(MONDAY);int[] opened={0};WeekGrid grid=new WeekGrid(service,map,(event,day,start,end)->opened[0]++,()->true,date->false);grid.setSize(756,1250);Point p=point(grid,DayOfWeek.MONDAY,14);click(grid,p.x,p.y,2);
            grid.dispatchEvent(new MouseEvent(grid,MouseEvent.MOUSE_PRESSED,0,0,p.x,p.y,1,false,MouseEvent.BUTTON1));grid.dispatchEvent(new MouseEvent(grid,MouseEvent.MOUSE_DRAGGED,0,InputEvent.BUTTON1_DOWN_MASK,p.x,p.y+72,0,false,MouseEvent.NOBUTTON));grid.dispatchEvent(new MouseEvent(grid,MouseEvent.MOUSE_RELEASED,0,0,p.x,p.y+72,1,false,MouseEvent.BUTTON1));ok(opened[0]==0,"failed date save still opened editor");
        });
        System.out.println("PLANNER COURSE UI RESULT: "+passed+" passed, "+failed+" failed");if(failed>0)System.exit(1);
    }
}
