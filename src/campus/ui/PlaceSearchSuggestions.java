package campus.ui;

import campus.map.CampusMap.Building;
import campus.places.PlaceSearchService;
import campus.places.PlaceSearchService.Match;
import java.awt.*;
import java.awt.event.*;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import javax.swing.*;
import javax.swing.event.*;

/** 검색 위치마다 재사용하는 입력 아래 결과 목록. 키보드와 한글 조합 입력을 보존한다. */
final class PlaceSearchSuggestions {
    static final String CLIENT_KEY="place.search.suggestions";
    private final JTextField query;
    private final Function<String,List<Match>> search;
    private final Consumer<Building> choose;
    private final JPopupMenu popup=new JPopupMenu();
    private final DefaultListModel<Match> entries=new DefaultListModel<>();
    private final JList<Match> list=new JList<>(entries);
    private final JLabel status=Theme.label(" ",11,Theme.MUTED);
    private final JScrollPane scroll=Theme.scroll(list);
    private long revision;
    private boolean completing,composing;

    PlaceSearchSuggestions(JTextField query,Function<String,List<Match>> search,Consumer<Building> choose){
        this.query=query;this.search=search;this.choose=choose;
        query.putClientProperty(CLIENT_KEY,this);
        popup.setName("place-search-suggestions");popup.setFocusable(false);popup.setLayout(new BorderLayout());
        popup.setBorder(BorderFactory.createLineBorder(Theme.LINE));
        list.setName("place-search-matches");list.setFocusable(false);list.setFixedCellHeight(40);
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);list.setBackground(Color.WHITE);
        list.setCellRenderer(new DefaultListCellRenderer(){
            @Override public Component getListCellRendererComponent(JList<?> view,Object value,int row,boolean selected,boolean focus){
                Match match=(Match)value;super.getListCellRendererComponent(view,label(match,query.getText()),row,selected,false);
                setFont(Theme.font(13,Font.PLAIN));setBorder(BorderFactory.createEmptyBorder(4,8,4,8));
                setBackground(selected?Theme.PALE_BLUE:Color.WHITE);setForeground(Theme.INK);
                setToolTipText(match.building().name()+" · "+match.matchedText());return this;
            }
        });
        list.addMouseListener(new MouseAdapter(){
            @Override public void mouseClicked(MouseEvent event){
                if(!SwingUtilities.isLeftMouseButton(event))return;int row=list.locationToIndex(event.getPoint());
                if(row>=0&&list.getCellBounds(row,row).contains(event.getPoint()))accept(row);
            }
        });
        status.setBorder(BorderFactory.createEmptyBorder(4,8,4,8));
        popup.add(scroll,BorderLayout.CENTER);popup.add(status,BorderLayout.SOUTH);
        query.getDocument().addDocumentListener(new DocumentListener(){
            public void insertUpdate(DocumentEvent event){refresh();}
            public void removeUpdate(DocumentEvent event){refresh();}
            public void changedUpdate(DocumentEvent event){refresh();}
        });
        query.addFocusListener(new FocusAdapter(){
            @Override public void focusGained(FocusEvent event){refresh();}
            @Override public void focusLost(FocusEvent event){dismiss();}
        });
        query.addInputMethodListener(new InputMethodListener(){
            public void inputMethodTextChanged(InputMethodEvent event){
                var text=event.getText();composing=text!=null&&event.getCommittedCharacterCount()<text.getEndIndex()-text.getBeginIndex();
            }
            public void caretPositionChanged(InputMethodEvent event){ }
        });
        query.addKeyListener(new KeyAdapter(){
            @Override public void keyPressed(KeyEvent event){
                if(composing||event.isConsumed()||event.isControlDown()||event.isAltDown()||event.isMetaDown()||event.isShiftDown())return;
                int key=event.getKeyCode();
                if((key==KeyEvent.VK_DOWN||key==KeyEvent.VK_UP)&&!campus.places.PlaceService.nameKey(query.getText()).isEmpty()){
                    if(!popup.isVisible())refresh();
                    if(!entries.isEmpty()){
                        int row=list.getSelectedIndex();int next=row<0?(key==KeyEvent.VK_DOWN?0:entries.size()-1)
                                :Math.floorMod(row+(key==KeyEvent.VK_DOWN?1:-1),entries.size());
                        list.setSelectedIndex(next);list.ensureIndexIsVisible(next);event.consume();
                    }
                }else if(key==KeyEvent.VK_ENTER&&popup.isVisible()&&!entries.isEmpty()){
                    accept(Math.max(0,list.getSelectedIndex()));event.consume();
                }else if(key==KeyEvent.VK_ESCAPE&&popup.isVisible()){dismiss();event.consume();}
            }
        });
        query.addHierarchyListener(event->{if((event.getChangeFlags()&HierarchyEvent.SHOWING_CHANGED)!=0&&!query.isShowing())dismiss();});
    }

    void refresh(){
        if(completing)return;long current=++revision;
        entries.clear();String text=query.getText();
        if(campus.places.PlaceService.nameKey(text).isEmpty()){dismiss();return;}
        search.apply(text).forEach(entries::addElement);
        status.setText(entries.isEmpty()?"일치하는 장소가 없습니다.":entries.size()+"개 장소");
        scroll.setVisible(!entries.isEmpty());
        SwingUtilities.invokeLater(()->{
            if(current!=revision||!query.isShowing()||!query.isFocusOwner())return;
            int width=Math.max(200,query.getWidth());Insets border=popup.getInsets();
            int contentHeight=status.getPreferredSize().height+border.top+border.bottom+(entries.isEmpty()?0:Math.min(8,entries.size())*40);
            int height=(contentHeight+7)/8*8;
            popup.setPopupSize(width,height);
            if(!popup.isVisible())popup.show(query,0,query.getHeight()+4);
        });
    }

    void dismiss(){revision++;popup.setVisible(false);}
    private void accept(int row){
        if(row<0||row>=entries.size())return;Building selected=entries.get(row).building();
        completing=true;
        try{query.setText(selected.name());dismiss();choose.accept(selected);}
        finally{completing=false;dismiss();}
    }

    static String highlight(String text,String query){
        StringBuilder html=new StringBuilder();int offset=0;
        for(var span:PlaceSearchService.spans(text,query)){
            html.append(Theme.html(text.substring(offset,span.start()))).append("<b><font color='#2463eb'>")
                    .append(Theme.html(text.substring(span.start(),span.end()))).append("</font></b>");offset=span.end();
        }
        return html.append(Theme.html(text.substring(offset))).toString();
    }

    static String label(Match match,String query){
        String main=match.field()==PlaceSearchService.Field.NAME?highlight(match.building().name(),query):Theme.html(match.building().name());
        String detail="";
        if(match.field()!=PlaceSearchService.Field.NAME){
            String text=match.matchedText();var spans=PlaceSearchService.spans(text,query);
            if(!spans.isEmpty()){
                int start=Math.max(0,spans.get(0).start()-24),end=Math.min(text.length(),Math.max(start+72,spans.get(0).end()+16));
                text=(start>0?"…":"")+text.substring(start,end)+(end<text.length()?"…":"");
            }
            detail="<br><small>"+(match.field()==PlaceSearchService.Field.NOTE?"메모: ":"이전 이름: ")+highlight(text,query)+"</small>";
        }
        return "<html>"+(match.favorite()?"★ ":"")+main+detail+"</html>";
    }
}
