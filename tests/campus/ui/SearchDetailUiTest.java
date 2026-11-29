package campus.ui;

import campus.map.*;
import campus.map.CampusMap.Building;
import campus.model.PlannerModel;
import campus.model.PlannerModel.*;
import campus.model.PlannerModel.Event;
import campus.places.PlaceSearchService;
import campus.timetable.TimetablePanel;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.lang.reflect.*;
import java.nio.file.*;
import java.text.AttributedString;
import java.time.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import javax.swing.*;

/** 모든 건물 검색 입력과 시간표→선택일 상세 연결을 실제 Swing 창에서 검증한다. */
public final class SearchDetailUiTest {
    private static CampusMap base;
    private static Path output;
    private static int passed,failed;
    private static final LocalDate MONDAY=LocalDate.of(2027,3,1);
    private interface Check{void run()throws Exception;}
    private static void test(String name,Check run){try{run.run();passed++;System.out.println("PASS "+name);}catch(Throwable ex){failed++;System.out.println("FAIL "+name);ex.printStackTrace();}}
    private static void ok(boolean value,String text){if(!value)throw new AssertionError(text);}
    private static <T>T edt(Callable<T> run)throws Exception{AtomicReference<T> value=new AtomicReference<>();AtomicReference<Throwable> error=new AtomicReference<>();SwingUtilities.invokeAndWait(()->{try{value.set(run.call());}catch(Throwable ex){error.set(ex);}});if(error.get()!=null)throw new AssertionError(error.get());return value.get();}
    private static Object field(Object object,String name)throws Exception{Field f=object.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(object);}
    private static <T>List<T> all(Container parent,Class<T> type){List<T> result=new ArrayList<>();for(Component child:parent.getComponents()){if(type.isInstance(child))result.add(type.cast(child));if(child instanceof Container container)result.addAll(all(container,type));}return result;}
    private static JTextField named(Container parent,String name){return all(parent,JTextField.class).stream().filter(field->name.equals(field.getName())).findFirst().orElseThrow();}
    private static PlaceSearchSuggestions suggestions(JTextField query){return (PlaceSearchSuggestions)query.getClientProperty(PlaceSearchSuggestions.CLIENT_KEY);}
    private static void await(Callable<Boolean> check)throws Exception{for(int i=0;i<100;i++){if(edt(check))return;Thread.sleep(20);}throw new AssertionError("UI condition timed out");}
    private static void focus(JTextField query,String text)throws Exception{edt(()->{query.requestFocusInWindow();return null;});await(query::isFocusOwner);edt(()->{query.setText(text);return null;});edt(()->null);}
    private static boolean press(JTextField query,int key)throws Exception{return edt(()->{KeyEvent event=new KeyEvent(query,KeyEvent.KEY_PRESSED,0,0,key,KeyEvent.CHAR_UNDEFINED);for(KeyListener listener:query.getKeyListeners())listener.keyPressed(event);return event.isConsumed();});}
    private static boolean visible(JTextField query)throws Exception{return ((JPopupMenu)field(suggestions(query),"popup")).isVisible();}
    private static int count(JTextField query)throws Exception{return ((DefaultListModel<?>)field(suggestions(query),"entries")).size();}
    private static void capture(Container content,String name)throws Exception{BufferedImage image=new BufferedImage(content.getWidth(),content.getHeight(),BufferedImage.TYPE_INT_RGB);Graphics2D g=image.createGraphics();content.printAll(g);g.dispose();ImageIO.write(image,"png",output.resolve(name).toFile());}
    private static final class Fixture{
        final CampusMap map=base.copyBasePlaces();final PlannerModel model=new PlannerModel();
        final Building first=pin("first","QA 공학관 1"),second=pin("second","QA 공학관 2");
        final PlaceSearchService engine=new PlaceSearchService(map,model);
        Building pin(String id,String name){var point=base.buildings().get(0).center();model.putPin(new Pin("pin:"+id,name,point.lat(),point.lon()));Building place=new Building("pin:"+id,name,List.of(point),point);map.putPlace(place);return place;}
    }
    private static MainFrame frame(Fixture fixture)throws Exception{return edt(()->{Path home=Files.createTempDirectory(output,"workspace-");MainFrame frame=new MainFrame(fixture.map,new RouteService(fixture.map),fixture.model,home.resolve("state.xml"));frame.setSize(1576,968);frame.setVisible(true);return frame;});}
    private static void close(MainFrame frame)throws Exception{edt(()->{((PlacesPanel)field(frame,"places")).closePopup();frame.closeMapWorkspace();frame.dispose();return null;});}
    private static JDialog editor(MainFrame frame,Event original)throws Exception{return edt(()->{TimetablePanel panel=(TimetablePanel)field(frame,"timetable");panel.refresh(MONDAY);Method create=TimetablePanel.class.getDeclaredMethod("createEditor",Event.class,DayOfWeek.class,LocalTime.class,LocalTime.class,Building.class);create.setAccessible(true);JDialog dialog=(JDialog)create.invoke(panel,original,DayOfWeek.MONDAY,LocalTime.of(9,0),LocalTime.of(10,0),null);dialog.setModal(false);dialog.setVisible(true);return dialog;});}
    private static void click(Component component,int x,int y){component.dispatchEvent(new MouseEvent(component,MouseEvent.MOUSE_CLICKED,0,0,x,y,1,false,MouseEvent.BUTTON1));}
    private static JComponent grid(MainFrame frame)throws Exception{return (JComponent)field(field(frame,"timetable"),"grid");}
    private static void clickEvent(MainFrame frame,DayOfWeek day,int hour)throws Exception{JComponent grid=grid(frame);BufferedImage image=new BufferedImage(grid.getWidth(),grid.getHeight(),BufferedImage.TYPE_INT_RGB);Graphics2D graphics=image.createGraphics();grid.paint(graphics);graphics.dispose();int width=(grid.getWidth()-56)/7;click(grid,56+(day.getValue()%7)*width+width/2,8+(hour-8)*72+8);}
    public static void main(String[] args)throws Exception{
        base=CampusMap.load(Path.of(args[0]));output=Path.of(args[1]).toAbsolutePath().getParent().resolve("search-detail-ui");Files.createDirectories(output);edt(()->{Theme.configureLookAndFeel();return null;});
        test("shared-engine-is-used-by-header-map-timetable-and-event-editor",()->{
            Fixture f=new Fixture();MainFrame frame=frame(f);JDialog dialog=null;
            try{Object engine=edt(()->field(frame,"placeSearch"));ok(edt(()->field(field(frame,"places"),"placeSearch"))==engine&&edt(()->field(field(frame,"timetable"),"placeSearch"))==engine,"search objects duplicated in main views");
                dialog=editor(frame,null);JDialog host=dialog;ok(edt(()->field(all(host,PlacePicker.class).get(0),"placeSearch"))==engine,"event editor has a separate search engine");
                ok(edt(()->suggestions(named(host,"event-place-search")))!=null&&edt(()->suggestions(named(host,"event-place-input")))!=null,"class search or typed place missing suggestions");
            }finally{if(dialog!=null){JDialog host=dialog;edt(()->{host.dispose();return null;});}close(frame);}
        });
        test("header-typing-shows-matching-results-without-changing-page-or-focus",()->{
            Fixture f=new Fixture();MainFrame frame=frame(f);
            try{edt(()->{Method show=MainFrame.class.getDeclaredMethod("showView",String.class);show.setAccessible(true);show.invoke(frame,"주간시간표");return null;});JTextField query=edt(()->named(frame,"global-place-search"));focus(query,"qa 공학");await(()->visible(query));
                ok(edt(()->count(query))==2&&edt(query::isFocusOwner)&&edt(()->field(frame,"activeView")).equals("주간시간표"),"live results stole focus or changed page");
                edt(()->{capture((JPopupMenu)field(suggestions(query),"popup"),"header-results.png");return null;});
                ok(press(query,KeyEvent.VK_DOWN)&&press(query,KeyEvent.VK_ENTER),"keyboard did not select result");await(()->!visible(query));
                ok(edt(()->frame.selectedBuilding()).id().equals(f.first.id())&&edt(()->field(frame,"activeView")).equals("지도"),"selected result did not open map");
            }finally{close(frame);}
        });
        test("map-search-uses-the-same-popup-and-mouse-selects-exact-building",()->{
            Fixture f=new Fixture();MainFrame frame=frame(f);
            try{JTextField query=edt(()->named(frame,"map-place-search"));focus(query,"qa공학관");await(()->visible(query));ok(edt(()->count(query))==2,"map filter differs");
                edt(()->{JList<?> list=(JList<?>)field(suggestions(query),"list");Rectangle row=list.getCellBounds(1,1);click(list,row.x+8,row.y+8);return null;});
                await(()->!visible(query));ok(edt(()->frame.selectedBuilding()).id().equals(f.second.id()),"clicked a different place");
            }finally{close(frame);}
        });
        test("class-registration-search-selects-building-without-saving-dialog",()->{
            Fixture f=new Fixture();MainFrame frame=frame(f);JDialog dialog=editor(frame,null);
            try{JTextField query=edt(()->named(dialog,"event-place-search"));focus(query,"qa공학");await(()->visible(query));ok(edt(()->count(query))==2,"class search results differ");press(query,KeyEvent.VK_DOWN);press(query,KeyEvent.VK_ENTER);await(()->!visible(query));
                ok(edt(()->all(dialog,PlacePicker.class).get(0).selection().buildingId()).equals(f.first.id())&&edt(dialog::isShowing)&&f.model.events().isEmpty(),"choosing result submitted or failed to bind class");
            }finally{edt(()->{dialog.dispose();return null;});close(frame);}
        });
        test("class-edit-and-direct-place-input-also-show-suggestions",()->{
            Fixture f=new Fixture();Event original=new Event("old","기존 수업",f.first.id(),LocalTime.of(9,0),LocalTime.of(10,0),Category.CLASS,DayOfWeek.MONDAY,null,"");f.model.putEvent(original);MainFrame frame=frame(f);JDialog dialog=editor(frame,original);
            try{JTextField query=edt(()->named(dialog,"event-place-input"));focus(query,"qa공학관2");await(()->visible(query));press(query,KeyEvent.VK_ENTER);await(()->!visible(query));ok(edt(()->all(dialog,PlacePicker.class).get(0).selection().buildingId()).equals(f.second.id())&&f.model.event("old").buildingId().equals(f.first.id()),"edit search changed model before saving or chose wrong building");}
            finally{edt(()->{dialog.dispose();return null;});close(frame);}
        });
        test("route-start-and-destination-search-share-engine-and-bind-real-buildings",()->{
            Fixture f=new Fixture();MainFrame frame=frame(f);RouteDialog dialog=edt(()->{Constructor<RouteDialog> constructor=RouteDialog.class.getDeclaredConstructor(JFrame.class,CampusMap.class,RouteService.class,PlannerModel.class,Building.class,Building.class,PlaceSearchService.class);constructor.setAccessible(true);RouteDialog route=constructor.newInstance(frame,f.map,new RouteService(f.map),f.model,null,null,field(frame,"placeSearch"));route.setModal(false);route.setVisible(true);return route;});
            try{for(String name:List.of("route-from-search","route-to-search")){JTextField query=edt(()->named(dialog,name));focus(query,name.contains("from")?"qa공학관1":"qa공학관2");await(()->visible(query));press(query,KeyEvent.VK_ENTER);await(()->!visible(query));}
                ok(edt(()->field(field(dialog,"from"),"placeSearch"))==edt(()->field(frame,"placeSearch"))&&edt(()->field(field(dialog,"to"),"placeSearch"))==edt(()->field(frame,"placeSearch")),"route creates separate engines");
                ok(((Building)edt(()->((JComboBox<?>)field(field(dialog,"from"),"choices")).getSelectedItem())).id().equals(f.first.id())&&((Building)edt(()->((JComboBox<?>)field(field(dialog,"to"),"choices")).getSelectedItem())).id().equals(f.second.id())&&edt(()->field(dialog,"result"))==null,"search submitted route or bound wrong endpoints");
            }finally{edt(()->{dialog.dispose();return null;});close(frame);}
        });
        test("no-match-clear-and-escape-close-without-losing-input",()->{
            Fixture f=new Fixture();MainFrame frame=frame(f);try{JTextField query=edt(()->named(frame,"global-place-search"));focus(query,"절대없는검색QA123");await(()->visible(query));ok(edt(()->count(query))==0,"unexpected result");press(query,KeyEvent.VK_ESCAPE);ok(edt(()->!visible(query)&&query.getText().equals("절대없는검색QA123")),"Escape cleared text or kept popup");
                edt(()->{query.setText(" \u00a0\u3000");return null;});edt(()->null);ok(edt(()->!visible(query)),"whitespace search opens full list");
            }finally{close(frame);}
        });
        test("korean-composition-enter-is-not-consumed-by-autocomplete",()->{
            Fixture f=new Fixture();MainFrame frame=frame(f);try{JTextField query=edt(()->named(frame,"global-place-search"));focus(query,"QA 공학");await(()->visible(query));
                edt(()->{InputMethodEvent composing=new InputMethodEvent(query,InputMethodEvent.INPUT_METHOD_TEXT_CHANGED,new AttributedString("학").getIterator(),0,null,null);for(InputMethodListener listener:query.getInputMethodListeners())listener.inputMethodTextChanged(composing);return null;});
                ok(!press(query,KeyEvent.VK_ENTER)&&edt(()->frame.selectedBuilding())==null,"IME composition selected a result");
                edt(()->{InputMethodEvent committed=new InputMethodEvent(query,InputMethodEvent.INPUT_METHOD_TEXT_CHANGED,new AttributedString("학").getIterator(),1,null,null);for(InputMethodListener listener:query.getInputMethodListeners())listener.inputMethodTextChanged(committed);return null;});
                ok(press(query,KeyEvent.VK_ENTER),"committed text cannot select suggestion");
            }finally{close(frame);}
        });
        test("highlight-escapes-markup-and-shows-matching-alias-or-memo-part",()->{
            Fixture f=new Fixture();Building b=f.pin("markup","QA <공학>&관");String label=PlaceSearchSuggestions.label(f.engine.match(b,"공학",false),"공학");ok(label.contains("&lt;")&&label.contains("&amp;")&&label.contains("<b>"),"markup not escaped or highlighted");
            f.model.setBuildingNote(b.id(),"앞부분 ".repeat(40)+"QA비밀메모 뒤부분");String memo=PlaceSearchSuggestions.label(f.engine.match(b,"QA비밀메모",true),"QA비밀메모");ok(memo.contains("QA비밀메모")&&memo.contains("메모:")&&memo.contains("<b>"),"matching memo truncated away");
        });
        test("weekly-click-expands-exact-detail-and-repeat-click-keeps-it-open",()->{
            Fixture f=new Fixture();Event mon=new Event("mon","월 수업",f.first.id(),LocalTime.of(13,0),LocalTime.of(14,0),Category.CLASS,DayOfWeek.MONDAY,null,"월 메모"),wed=new Event("wed","수 수업",f.second.id(),LocalTime.of(13,0),LocalTime.of(14,0),Category.CLASS,DayOfWeek.WEDNESDAY,null,"수 메모");f.model.putEvent(mon);f.model.putEvent(wed);MainFrame frame=frame(f);
            try{edt(()->{Method show=MainFrame.class.getDeclaredMethod("showView",String.class);show.setAccessible(true);show.invoke(frame,"주간시간표");frame.changeDate(MONDAY);frame.validate();clickEvent(frame,DayOfWeek.WEDNESDAY,13);return null;});edt(()->null);
                ok(edt(()->field(field(frame,"daily"),"expandedEvent")).equals("wed")&&edt(()->frame.selectedDate()).equals(MONDAY.plusDays(2)),"clicked day/detail not linked");
                edt(()->{clickEvent(frame,DayOfWeek.WEDNESDAY,13);return null;});ok(edt(()->all(((SchedulePanel)field(frame,"daily")).panel,JPanel.class).stream().filter(panel->"schedule-details:wed".equals(panel.getName())).count())==1,"repeated click collapsed or duplicated detail");
                edt(()->{capture(frame.getLayeredPane(),"weekly-auto-expanded.png");clickEvent(frame,DayOfWeek.MONDAY,13);return null;});ok(edt(()->field(field(frame,"daily"),"expandedEvent")).equals("mon"),"new selection kept previous detail");
            }finally{close(frame);}
        });
        test("weekly-personal-and-canceled-events-expand-with-correct-actions",()->{
            Fixture f=new Fixture();Event canceled=new Event("cancel","휴강 수업",f.first.id(),LocalTime.of(13,0),LocalTime.of(14,0),Category.CLASS,DayOfWeek.WEDNESDAY,null,"");Event personal=new Event("once","개인 약속",f.second.id(),LocalTime.of(15,0),LocalTime.of(16,0),Category.APPOINTMENT,null,MONDAY.plusDays(2),"약속 메모");f.model.putEvent(canceled);f.model.putEvent(personal);f.model.toggleCancellation("cancel",MONDAY.plusDays(2));MainFrame frame=frame(f);
            try{edt(()->{Method show=MainFrame.class.getDeclaredMethod("showView",String.class);show.setAccessible(true);show.invoke(frame,"주간시간표");frame.changeDate(MONDAY);frame.validate();clickEvent(frame,DayOfWeek.WEDNESDAY,13);return null;});
                ok(edt(()->all(((SchedulePanel)field(frame,"daily")).panel,JButton.class).stream().anyMatch(button->button.getText().equals("복원"))),"canceled event actions missing");
                edt(()->{clickEvent(frame,DayOfWeek.WEDNESDAY,15);return null;});ok(edt(()->field(field(frame,"daily"),"expandedEvent")).equals("once")&&edt(()->all(((SchedulePanel)field(frame,"daily")).panel,JButton.class).stream().anyMatch(button->button.getText().equals("오늘 제외"))),"personal event detail missing");
            }finally{close(frame);}
        });
        test("blank-time-click-and-disposed-search-do-not-open-unrelated-details-or-popups",()->{
            Fixture f=new Fixture();MainFrame frame=frame(f);JTextField query=edt(()->named(frame,"global-place-search"));
            try{edt(()->{Method show=MainFrame.class.getDeclaredMethod("showView",String.class);show.setAccessible(true);show.invoke(frame,"주간시간표");frame.changeDate(MONDAY);frame.validate();clickEvent(frame,DayOfWeek.TUESDAY,16);return null;});ok(edt(()->field(field(frame,"daily"),"expandedEvent"))==null,"blank time chose a random event");
                focus(query,"QA공학");await(()->visible(query));close(frame);edt(()->null);ok(edt(()->!visible(query)),"disposed frame leaked search popup");
            }finally{if(edt(frame::isDisplayable))close(frame);}
        });
        System.out.println("SEARCH DETAIL UI RESULT: "+passed+" passed, "+failed+" failed");System.exit(failed==0?0:1);
    }
}
