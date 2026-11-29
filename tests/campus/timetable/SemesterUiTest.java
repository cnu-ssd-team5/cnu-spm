package campus.timetable;

import campus.map.CampusMap;
import campus.map.RouteService;
import campus.model.*;
import campus.model.PlannerModel.*;
import campus.model.PlannerModel.Event;
import campus.folder.FolderModule;
import campus.materials.CourseMaterialsPanel;
import campus.ui.MainFrame;
import campus.ui.SemesterManagerDialog;
import campus.ui.Theme;
import campus.ui.DatePicker;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.lang.reflect.*;
import java.nio.file.*;
import java.time.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import javax.swing.*;

/** 실제 Swing 입력·설정·학기 필터·자료함·배치를 함께 검증한다. */
public final class SemesterUiTest {
    private static int passed,failed;
    private static CampusMap map;
    private static CampusMap.Building building;
    private static Path output;
    private static final LocalDate DATE=LocalDate.of(2027,3,1);
    private static final Semester FIRST=new Semester("first","2027년 1학기",DATE,LocalDate.of(2027,6,30));
    private static final Semester SECOND=new Semester("second","2027년 2학기",LocalDate.of(2027,9,1),LocalDate.of(2027,12,31));
    private interface Check{void run()throws Exception;}
    private static void test(String name,Check run)throws Exception {
        AtomicReference<Throwable> error=new AtomicReference<>();
        SwingUtilities.invokeAndWait(()->{try{run.run();}catch(Throwable ex){error.set(ex);}});
        if(error.get()==null){passed++;System.out.println("PASS "+name);}else{failed++;System.out.println("FAIL "+name);error.get().printStackTrace();}
    }
    private static void ok(boolean actual,String message){if(!actual)throw new AssertionError(message);}
    private static <T> List<T> all(Container parent,Class<T> type){
        List<T> result=new ArrayList<>();for(Component child:parent.getComponents()){
            if(type.isInstance(child))result.add(type.cast(child));if(child instanceof Container container)result.addAll(all(container,type));
        }return result;
    }
    private static <T extends Component>T named(Container root,String name,Class<T> type){return all(root,type).stream().filter(c->name.equals(c.getName())).findFirst().orElseThrow();}
    private static Object field(Object object,String name)throws Exception{Field f=object.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(object);}
    private static PlannerModel model(){PlannerModel m=new PlannerModel();m.putSemester(FIRST);m.putSemester(SECOND);return m;}
    private static Event course(String id,Semester term){return new Event(id,"Algorithms",building.id(),LocalTime.of(9,0),LocalTime.of(10,0),Category.CLASS,DayOfWeek.MONDAY,null,"","","",term);}
    private static PlannerModel annualModel(){PlannerModel m=model();for(Semester term:List.of(FIRST,SECOND))m.putEvent(new Event(term.id(),term==FIRST?"1학기 과목":"2학기 과목",building.id(),LocalTime.of(9,0),LocalTime.of(10,0),Category.CLASS,DayOfWeek.MONDAY,null,"","","",term));return m;}
    private static JDialog editor(TimetablePanel panel,Event original){panel.refresh(DATE);return panel.createEditor(original,DayOfWeek.MONDAY,LocalTime.of(9,0),LocalTime.of(10,0),building);}
    private static JComboBox<?> category(JDialog editor){return all(editor,JComboBox.class).stream().filter(c->"일정 종류".equals(c.getAccessibleContext().getAccessibleName())).findFirst().orElseThrow();}
    private static void capture(JDialog dialog,String file)throws Exception{
        dialog.addNotify();dialog.validate();capture(dialog.getContentPane(),file);
    }
    private static void capture(Container component,String file)throws Exception{
        BufferedImage image=new BufferedImage(component.getWidth(),component.getHeight(),BufferedImage.TYPE_INT_RGB);
        Graphics2D g=image.createGraphics();g.setColor(Color.WHITE);g.fillRect(0,0,image.getWidth(),image.getHeight());component.printAll(g);g.dispose();ImageIO.write(image,"png",output.resolve(file).toFile());
    }
    private static void values(SemesterManagerDialog manager,String name,String start,String end){
        named(manager,"semester-name",JTextField.class).setText(name);named(manager,"semester-start",DatePicker.class).setDate(LocalDate.parse(start));named(manager,"semester-end",DatePicker.class).setDate(LocalDate.parse(end));
    }
    private static void confirmDelete(SemesterManagerDialog manager){
        javax.swing.Timer answer=new javax.swing.Timer(30,e->{
            for(Window window:Window.getWindows())if(window instanceof JDialog dialog&&dialog.isShowing())
                for(JOptionPane pane:all(dialog,JOptionPane.class))pane.setValue(JOptionPane.YES_OPTION);
        });
        answer.start();try{named(manager,"semester-delete",JButton.class).doClick();}finally{answer.stop();}
    }

    public static void main(String[] args)throws Exception {
        map=CampusMap.load(Path.of(args[0]));building=map.buildings().stream().filter(b->!b.name().isBlank()).findFirst().orElseThrow();
        output=Path.of(args[1]).toAbsolutePath().getParent().resolve("semester-ui");Files.createDirectories(output);
        Theme.configureLookAndFeel();
        test("date-picker-selects-year-month-day-without-typing",()->{
            DatePicker picker=new DatePicker(LocalDate.of(2028,1,31));
            ok(all(picker,JTextField.class).isEmpty(),"date still needs text input");
            var choices=all(picker,JComboBox.class);ok(choices.size()==3&&choices.stream().noneMatch(JComboBox::isEditable),"date selectors editable");
            ok(choices.stream().map(c->c.getAccessibleContext().getAccessibleName()).toList().equals(List.of("년","월","일")),"date labels missing");
        });
        test("date-picker-clamps-leap-year-and-month-end",()->{
            DatePicker picker=new DatePicker(LocalDate.of(2028,1,31));var choices=all(picker,JComboBox.class);
            choices.get(1).setSelectedItem(2);ok(picker.date().equals(LocalDate.of(2028,2,29)),"leap day missing");
            choices.get(0).setSelectedItem(2027);ok(picker.date().equals(LocalDate.of(2027,2,28)),"non-leap day not clamped");
            picker.setDate(LocalDate.of(2027,3,31));choices.get(1).setSelectedItem(4);ok(picker.date().equals(LocalDate.of(2027,4,30)),"month end invalid");
            picker.setDate(LocalDate.of(1899,12,31));ok(picker.date().equals(LocalDate.of(1899,12,31)),"imported date changed");
        });
        test("manager-date-selectors-fit-minimum-size-and-restore-definition",()->{
            SemesterManagerDialog dialog=new SemesterManagerDialog(null,model(),()->true,DATE,FIRST);
            try{dialog.setSize(640,460);dialog.addNotify();dialog.validate();
                DatePicker start=named(dialog,"semester-start",DatePicker.class),end=named(dialog,"semester-end",DatePicker.class);
                ok(start.date().equals(FIRST.start())&&end.date().equals(FIRST.end()),"saved dates not restored");
                for(DatePicker picker:List.of(start,end))for(JComboBox<?> choice:all(picker,JComboBox.class)){
                    Point p=SwingUtilities.convertPoint(choice,0,0,dialog.getContentPane());
                    ok(choice.getWidth()>=40&&p.x>=0&&p.x+choice.getWidth()<=dialog.getContentPane().getWidth(),"date control clipped");
                }
                capture(dialog,"semester-settings-minimum.png");
            }finally{dialog.dispose();}
        });
        test("class-shows-semester-row-directly-below-category",()->{
            TimetablePanel panel=new TimetablePanel(map,model(),()->true);JDialog dialog=editor(panel,null);
            try{capture(dialog,"event-class.png");JPanel row=named(dialog,"event-semester-fields",JPanel.class);JComboBox<?> kind=category(dialog);
                ok(row.isVisible()&&SwingUtilities.convertPoint(row,0,0,dialog).y>SwingUtilities.convertPoint(kind,0,0,dialog).y,"semester is not below category");ok(named(dialog,"event-semester-settings",JButton.class).getPreferredSize().width==28,"settings not compact");}
            finally{dialog.dispose();}
        });
        test("non-class-hides-semester-and-custom-text-class-restores-it",()->{
            JDialog dialog=editor(new TimetablePanel(map,model(),()->true),null);
            try{category(dialog).setSelectedItem(Category.OTHER);ok(!named(dialog,"event-semester-fields",JPanel.class).isVisible(),"non-class still shows semester");
                ((JTextField)category(dialog).getEditor().getEditorComponent()).setText("수업");ok(named(dialog,"event-semester-fields",JPanel.class).isVisible(),"typed class not detected");}
            finally{dialog.dispose();}
        });
        test("class-save-carries-selected-semester",()->{
            PlannerModel m=model();JDialog dialog=editor(new TimetablePanel(map,m,()->true),null);
            try{all(dialog,JTextField.class).get(0).setText("Term class");named(dialog,"event-semester",JComboBox.class).setSelectedItem(FIRST);dialog.getRootPane().getDefaultButton().doClick();
                ok(m.events().size()==1&&m.events().get(0).semester().equals(FIRST),"term not saved");}
            finally{dialog.dispose();}
        });
        test("one-off-class-can-pick-semester-without-changing-its-date",()->{
            PlannerModel m=model();JDialog dialog=editor(new TimetablePanel(map,m,()->true),null);
            try{all(dialog,JRadioButton.class).stream().filter(b->b.getText().equals("선택한 날짜만")).findFirst().orElseThrow().doClick();
                ok(named(dialog,"event-semester",JComboBox.class).isEnabled(),"once class semester disabled");
                all(dialog,JTextField.class).get(0).setText("Extra class");named(dialog,"event-semester",JComboBox.class).setSelectedItem(FIRST);dialog.getRootPane().getDefaultButton().doClick();
                ok(m.events().get(0).date().equals(DATE)&&m.events().get(0).semester().equals(FIRST),"once date/semester changed");}
            finally{dialog.dispose();}
        });
        test("changing-class-to-personal-clears-semester",()->{
            PlannerModel m=model();Event original=course("old",FIRST);m.putEvent(original);JDialog dialog=editor(new TimetablePanel(map,m,()->true),original);
            try{category(dialog).setSelectedItem(Category.APPOINTMENT);dialog.getRootPane().getDefaultButton().doClick();ok(m.event("old").semester()==null&&m.event("old").category()==Category.APPOINTMENT,"personal event keeps term");}
            finally{dialog.dispose();}
        });
        test("editor-gear-opens-shared-manager-and-refreshes-choices",()->{
            PlannerModel m=new PlannerModel();JDialog dialog=editor(new TimetablePanel(map,m,()->true),null);AtomicReference<Throwable> error=new AtomicReference<>();
            javax.swing.Timer close=new javax.swing.Timer(50,e->{
                for(Window window:Window.getWindows())if(window instanceof SemesterManagerDialog manager&&manager.isShowing()){
                    try{ok(manager.getOwner()==dialog,"settings manager is not owned by the event editor");values(manager,"내 계절학기","2027-07-01","2027-07-28");named(manager,"semester-save",JButton.class).doClick();}
                    catch(Throwable ex){error.set(ex);}finally{manager.dispose();}
                }
            });
            close.start();try{named(dialog,"event-semester-settings",JButton.class).doClick();
                if(error.get()!=null)throw new AssertionError(error.get());
                Object selected=named(dialog,"event-semester",JComboBox.class).getSelectedItem();ok(selected instanceof Semester term&&term.name().equals("내 계절학기"),"manager result not selected");}
            finally{close.stop();dialog.dispose();}
        });
        test("manager-add-validates-and-persists-custom-dates",()->{
            PlannerModel m=new PlannerModel();int[] saves={0};SemesterManagerDialog dialog=new SemesterManagerDialog(null,m,()->{saves[0]++;return true;},DATE,null);
            try{values(dialog,"나의 1학기","2027-03-03","2027-06-09");named(dialog,"semester-save",JButton.class).doClick();
                ok(saves[0]==1&&m.semesters().size()==1&&m.semesters().get(0).start().equals(LocalDate.of(2027,3,3)),"custom dates not saved");capture(dialog,"semester-settings.png");}
            finally{dialog.dispose();}
        });
        test("manager-empty-name-reversed-range-and-duplicate-name-do-not-mutate",()->{
            PlannerModel m=model();SemesterManagerDialog dialog=new SemesterManagerDialog(null,m,()->{throw new AssertionError("invalid data persisted");},DATE,null);
            try{values(dialog," ","2027-03-01","2027-04-01");named(dialog,"semester-save",JButton.class).doClick();ok(m.semesters().size()==2,"empty name added");
                values(dialog,FIRST.name(),"2027-07-01","2027-07-31");named(dialog,"semester-save",JButton.class).doClick();ok(m.semesters().size()==2,"duplicate name added");
                values(dialog,"bad","2027-08-01","2027-07-01");named(dialog,"semester-save",JButton.class).doClick();ok(m.semesters().size()==2,"reversed range added");}
            finally{dialog.dispose();}
        });
        test("manager-edit-rebinds-existing-courses",()->{
            PlannerModel m=model();m.putEvent(course("a",FIRST));SemesterManagerDialog dialog=new SemesterManagerDialog(null,m,()->true,DATE,FIRST);
            try{values(dialog,"수정한 1학기","2027-03-01","2027-06-15");named(dialog,"semester-save",JButton.class).doClick();ok(m.event("a").semester().name().equals("수정한 1학기"),"course term not updated");}
            finally{dialog.dispose();}
        });
        test("manager-delete-confirms-unassigns-and-retains-course",()->{
            PlannerModel m=model();m.putEvent(course("a",FIRST));SemesterManagerDialog dialog=new SemesterManagerDialog(null,m,()->true,DATE,FIRST);
            try{confirmDelete(dialog);ok(m.semester(FIRST.id())==null&&m.event("a")!=null&&m.event("a").semester()==null,"delete removed course");}
            finally{dialog.dispose();}
        });
        test("manager-bulk-assignment-is-explicit",()->{
            PlannerModel m=new PlannerModel();m.putEvent(course("a",null));SemesterManagerDialog dialog=new SemesterManagerDialog(null,m,()->true,DATE,null);
            try{ok(!named(dialog,"semester-assign-unassigned",JCheckBox.class).isSelected(),"bulk assignment defaults on");
                values(dialog,"연결할 학기","2027-03-01","2027-06-30");named(dialog,"semester-assign-unassigned",JCheckBox.class).setSelected(true);named(dialog,"semester-save",JButton.class).doClick();ok(m.event("a").semester()!=null,"bulk assignment ignored");}
            finally{dialog.dispose();}
        });
        test("manager-failed-save-keeps-pending-definition-for-retry",()->{
            PlannerModel m=new PlannerModel();SemesterManagerDialog dialog=new SemesterManagerDialog(null,m,()->false,DATE,null);
            try{values(dialog,"pending","2027-03-01","2027-06-30");named(dialog,"semester-save",JButton.class).doClick();named(dialog,"semester-save",JButton.class).doClick();
                ok(m.semesters().size()==1&&named(dialog,"semester-error",JLabel.class).getText().contains("다시"),"failed retry duplicates or reports success");}
            finally{dialog.dispose();}
        });
        test("header-selection-navigates-to-semester-and-stays-compact",()->{
            TimetablePanel panel=new TimetablePanel(map,model(),()->true);panel.refresh(DATE);
            named(panel,"timetable-semester",JComboBox.class).setSelectedItem(SECOND);
            JLabel period=(JLabel)field(panel,"period");ok(period.getText().contains("8/29")&&period.getText().contains("9/4"),"term did not navigate to its starting week");
            JButton gear=named(panel,"timetable-semester-settings",JButton.class);ok(gear.getIcon()!=null&&gear.getPreferredSize().height==28,"header gear missing");
        });
        test("semester-jump-is-followed-by-one-continuous-calendar",()->{
            TimetablePanel panel=new TimetablePanel(map,annualModel(),()->true);panel.refresh(DATE);JComboBox<?> jump=named(panel,"timetable-semester",JComboBox.class);jump.setSelectedItem(FIRST);panel.refresh(LocalDate.of(2027,9,6));TimetableService service=(TimetableService)field(panel,"service");
            ok(jump.getSelectedItem().equals(SECOND)&&service.visibleEvents().stream().map(Event::id).toList().equals(List.of(SECOND.id())),"old academic selection still filters September");
            jump.setSelectedItem("학기로 이동");ok(service.visibleEvents().size()==1&&field(panel,"selectedDate").equals(LocalDate.of(2027,9,6)),"placeholder changed calendar visibility");
        });
        test("week-buttons-cross-from-spring-to-fall-and-back-with-right-date",()->{
            PlannerModel m=annualModel();Path home=Files.createTempDirectory(output,"annual-");MainFrame frame=new MainFrame(map,new RouteService(map),m,home.resolve("state.xml"));
            try{Method show=MainFrame.class.getDeclaredMethod("showView",String.class);show.setAccessible(true);show.invoke(frame,"주간시간표");JComboBox<?> jump=named(frame,"timetable-semester",JComboBox.class);jump.setSelectedItem(FIRST);
                for(int i=0;i<28;i++)named(frame,"timetable-week-next",JButton.class).doClick(0);
                LocalDate fall=FIRST.start().plusWeeks(28);TimetableService service=(TimetableService)field(field(frame,"timetable"),"service");
                ok(field(frame,"selectedDate").equals(fall)&&jump.getSelectedItem().equals(SECOND)&&service.visibleEvents().stream().anyMatch(event->event.id().equals(SECOND.id())),"next week stalled in spring schedule");
                ok(field(field(frame,"daily"),"date").equals(fall),"right day did not follow annual navigation");frame.setSize(1576,968);frame.addNotify();frame.validate();capture(frame.getContentPane(),"unified-fall-week.png");
                for(int i=0;i<28;i++)named(frame,"timetable-week-previous",JButton.class).doClick(0);
                ok(field(frame,"selectedDate").equals(FIRST.start())&&jump.getSelectedItem().equals(FIRST)&&service.visibleEvents().stream().anyMatch(event->event.id().equals(FIRST.id())),"previous week failed to restore spring");
            }finally{frame.closeMapWorkspace();frame.dispose();}
        });
        test("semester-jump-veto-retains-current-date-and-calendar",()->{
            TimetablePanel panel=new TimetablePanel(map,annualModel(),()->true,date->false);panel.refresh(DATE);JComboBox<?> jump=named(panel,"timetable-semester",JComboBox.class);jump.setSelectedItem(SECOND);
            ok(field(panel,"selectedDate").equals(DATE)&&jump.getSelectedItem().equals(FIRST)&&((TimetableService)field(panel,"service")).visibleEvents().get(0).id().equals(FIRST.id()),"failed navigation changed visible semester");
        });
        test("registration-default-follows-date-but-existing-course-keeps-its-semester",()->{
            PlannerModel m=annualModel();TimetablePanel panel=new TimetablePanel(map,m,()->true);panel.refresh(DATE);named(panel,"timetable-semester",JComboBox.class).setSelectedItem(FIRST);panel.refresh(LocalDate.of(2027,9,6));
            JDialog added=panel.createEditor(null,DayOfWeek.MONDAY,LocalTime.of(11,0),LocalTime.NOON,null);
            try{ok(named(added,"event-semester",JComboBox.class).getSelectedItem().equals(SECOND),"new fall class defaults to spring");}finally{added.dispose();}
            JDialog edited=panel.createEditor(m.event(FIRST.id()),DayOfWeek.MONDAY,LocalTime.of(9,0),LocalTime.of(10,0),null);
            try{ok(named(edited,"event-semester",JComboBox.class).getSelectedItem().equals(FIRST),"viewing fall rewrote existing spring course");}finally{edited.dispose();}
        });
        test("boundary-week-shows-fall-and-new-wednesday-class-gets-fall-default",()->{
            PlannerModel m=annualModel();m.putEvent(new Event("fall-wed","2학기 첫 수업",building.id(),LocalTime.of(11,0),LocalTime.NOON,Category.CLASS,DayOfWeek.WEDNESDAY,null,"","","",SECOND));TimetablePanel panel=new TimetablePanel(map,m,()->true);panel.refresh(DATE);named(panel,"timetable-semester",JComboBox.class).setSelectedItem(FIRST);panel.refresh(LocalDate.of(2027,8,29));
            ok(named(panel,"timetable-semester",JComboBox.class).getSelectedItem().equals("학기로 이동")&&((TimetableService)field(panel,"service")).visibleEvents().stream().anyMatch(event->event.id().equals("fall-wed")),"boundary week's fall class hidden");
            JDialog dialog=panel.createEditor(null,DayOfWeek.WEDNESDAY,LocalTime.of(13,0),LocalTime.of(14,0),null);
            try{ok(named(dialog,"event-semester",JComboBox.class).getSelectedItem().equals(SECOND),"day-specific semester default missed start of fall");}finally{dialog.dispose();}
        });
        test("schedule-context-switch-does-not-leak-other-model-semesters",()->{
            TimetablePanel panel=new TimetablePanel(map,model(),()->true);panel.setScheduleContext(map,new PlannerModel());
            ok(named(panel,"timetable-semester",JComboBox.class).getItemCount()==1,"old model terms leaked");
        });
        test("materials-semester-filter-keeps-identical-course-titles-separate",()->{
            PlannerModel m=model();m.putEvent(course("a",FIRST));m.putEvent(course("b",SECOND));m.putEvent(course("c",null));
            Event same=course("d",FIRST);m.putEvent(new Event(same.id(),same.title(),"online",same.start(),same.end(),same.category(),DayOfWeek.WEDNESDAY,null,"","","",FIRST));Path home=Files.createTempDirectory(output,"materials-");
            try(FolderModule folders=new FolderModule(home,map,m)){
                folders.syncSchedules();CourseMaterialsPanel panel=new CourseMaterialsPanel(m,map,folders);panel.refresh();JPanel courses=(JPanel)field(panel,"courses");ok(courses.getComponentCount()==3,"different semester titles collapsed");
                JComboBox<?> filter=named(panel,"materials-semester",JComboBox.class);filter.setSelectedItem(FIRST);ok(courses.getComponentCount()==1,"term materials not filtered");
                filter.setSelectedItem("학기 미지정");ok(courses.getComponentCount()==1,"unassigned materials missing");
                ok(named(panel,"materials-files",JButton.class).isEnabled(),"semester file browser unavailable");
                JFrame host=new JFrame();try{host.setContentPane(panel);host.setSize(1000,600);host.addNotify();host.validate();capture(panel,"materials-semester.png");}finally{host.dispose();}
            }
        });
        test("main-frame-header-layout-and-date-navigation-at-two-sizes",()->{
            PlannerModel m=model();m.putEvent(course("a",FIRST));Path home=Files.createTempDirectory(output,"workspace-");MainFrame frame=new MainFrame(map,new RouteService(map),m,home.resolve("planner-state.xml"));
            try{
                Method show=MainFrame.class.getDeclaredMethod("showView",String.class);show.setAccessible(true);show.invoke(frame,"주간시간표");
                frame.setSize(1576,968);frame.addNotify();frame.validate();
                JComboBox<?> selector=named(frame,"timetable-semester",JComboBox.class);selector.setSelectedItem(FIRST);frame.validate();
                Object date=field(frame,"selectedDate");ok(date.equals(FIRST.start()),"MainFrame selected date not updated");
                capture(frame.getContentPane(),"weekly-semester.png");
                frame.setSize(1130,680);frame.validate();JButton gear=named(frame,"timetable-semester-settings",JButton.class);
                ok(selector.getWidth()>=140&&selector.getX()+selector.getWidth()<=selector.getParent().getWidth()&&gear.getWidth()==28,"controls clipped at minimum size");
                capture(frame.getContentPane(),"weekly-semester-minimum.png");
            }finally{frame.closeMapWorkspace();frame.dispose();}
        });
        System.out.println("SEMESTER UI RESULT: "+passed+" passed, "+failed+" failed");
        if(failed>0)System.exit(1);
    }
}
