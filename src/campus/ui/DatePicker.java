package campus.ui;

import java.awt.*;
import java.time.LocalDate;
import java.time.YearMonth;
import javax.swing.*;

/** 직접 타이핑하지 않고 연도·월·일을 각각 고르는 날짜 입력. */
public final class DatePicker extends JPanel {
    private static final Integer[] YEARS=java.util.stream.IntStream.rangeClosed(1900,9999).boxed().toArray(Integer[]::new);
    private final JComboBox<Integer> year=new JComboBox<>(YEARS),month=new JComboBox<>(),day=new JComboBox<>();
    private boolean updating;

    public DatePicker(LocalDate date){
        super(new GridBagLayout());setOpaque(false);
        year.setPrototypeDisplayValue(9999);month.setPrototypeDisplayValue(12);day.setPrototypeDisplayValue(31);
        for(int value=1;value<=12;value++)month.addItem(value);
        GridBagConstraints c=new GridBagConstraints();c.gridy=0;c.fill=GridBagConstraints.HORIZONTAL;
        JComboBox<?>[] choices={year,month,day};String[] units={"년","월","일"};
        for(int index=0;index<choices.length;index++){
            JComboBox<?> choice=choices[index];choice.setMaximumRowCount(12);
            choice.getAccessibleContext().setAccessibleName(units[index]);
            choice.setPreferredSize(new Dimension(index==0?100:64,28));
            JPanel field=Theme.choiceField(choice,null,null);
            String unit=units[index];
            choice.setRenderer(new DefaultListCellRenderer(){
                @Override public Component getListCellRendererComponent(JList<?> list,Object value,int row,boolean selected,boolean focus){
                    super.getListCellRendererComponent(list,value==null?"":value+unit,row,selected,focus);
                    setBorder(BorderFactory.createEmptyBorder(row<0?0:4,row<0?0:8,row<0?0:4,row<0?0:8));return this;
                }
            });
            c.gridx=index;c.weightx=index==0?1.4:1;c.insets=new Insets(0,index==0?0:8,0,0);add(field,c);
        }
        year.addActionListener(e->updateDays());month.addActionListener(e->updateDays());
        setDate(date);
    }

    public LocalDate date(){return LocalDate.of((Integer)year.getSelectedItem(),(Integer)month.getSelectedItem(),(Integer)day.getSelectedItem());}

    public void setDate(LocalDate date){
        updating=true;
        try{
            int value=date.getYear();
            if(value<1900||value>9999){boolean found=false;for(int i=0;i<year.getItemCount();i++)found|=year.getItemAt(i)==value;if(!found)year.addItem(value);}
            year.setSelectedItem(value);month.setSelectedItem(date.getMonthValue());
            populateDays(date.getDayOfMonth());
        }finally{updating=false;}
    }

    private void updateDays(){
        if(updating||year.getSelectedItem()==null||month.getSelectedItem()==null)return;
        updating=true;
        try{populateDays(day.getSelectedItem() instanceof Integer value?value:1);}finally{updating=false;}
    }

    private void populateDays(int selected){
        int length=YearMonth.of((Integer)year.getSelectedItem(),(Integer)month.getSelectedItem()).lengthOfMonth();
        day.removeAllItems();for(int value=1;value<=length;value++)day.addItem(value);
        day.setSelectedItem(Math.min(selected,length));
    }
}
