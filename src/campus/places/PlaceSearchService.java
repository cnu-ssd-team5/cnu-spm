package campus.places;

import campus.map.CampusMap;
import campus.map.CampusMap.Building;
import campus.model.PlannerModel;
import java.util.*;
import java.util.regex.Pattern;

/** 화면들이 공유하는 교내 장소 검색. Swing과 독립적이며 현재 지도·시간표를 사용한다. */
public final class PlaceSearchService {
    public enum Field { NAME, ORIGINAL_NAME, NOTE }
    public record Match(Building building,Field field,String matchedText,boolean favorite) { }
    public record Span(int start,int end) { }
    private CampusMap map;
    private PlannerModel model;

    public PlaceSearchService(CampusMap map,PlannerModel model){setContext(map,model);}
    public void setContext(CampusMap map,PlannerModel model){this.map=Objects.requireNonNull(map);this.model=Objects.requireNonNull(model);}

    public List<Match> search(String text){return search(text,true);}
    public List<Match> search(String text,boolean includeNotes){
        String key=PlaceService.nameKey(text);
        return map.buildings().stream().map(building->match(building,text,includeNotes)).filter(Objects::nonNull)
                .sorted(Comparator.comparingInt((Match result)->rank(result,key)).thenComparing(result->!result.favorite())
                        .thenComparing(result->result.building().name()).thenComparing(result->result.building().id())).toList();
    }

    public Match match(Building building,String text,boolean includeNotes){
        if(building==null)return null;
        String key=PlaceService.nameKey(text);
        if(PlaceService.hasName(building)){
            Match name=PlaceService.nameKey(building.name()).contains(key)?new Match(building,Field.NAME,building.name(),model.isFavorite(building.id())):null;
            String original=map.originalName(building.id());
            Match alias=PlaceService.nameKey(original).contains(key)?new Match(building,Field.ORIGINAL_NAME,original,model.isFavorite(building.id())):null;
            if(name!=null&&alias!=null)return rank(name,key)<=rank(alias,key)?name:alias;
            if(name!=null||alias!=null)return name!=null?name:alias;
        }
        String note=model.buildingNote(building.id());
        return includeNotes&&!key.isEmpty()&&PlaceService.nameKey(note).contains(key)
                ?new Match(building,Field.NOTE,note,model.isFavorite(building.id())):null;
    }

    public boolean matchesName(Building building,String text){return match(building,text,false)!=null;}
    public List<Building> exact(String text){return PlaceService.matchingPlaces(map,text);}
    private static int rank(Match result,String key){
        if(result.field()==Field.NOTE)return 6;
        String name=PlaceService.nameKey(result.matchedText());
        int offset=result.field()==Field.ORIGINAL_NAME?1:0;
        return (name.equals(key)?0:name.startsWith(key)?2:4)+offset;
    }

    /** 공백·대소문자를 무시한 검색 결과를 원문 글자 위치로 돌려준다. */
    public static List<Span> spans(String text,String query){
        String key=PlaceService.nameKey(query);if(key.isEmpty())return List.of();
        StringJoiner expression=new StringJoiner("[\\p{javaWhitespace}\\p{Zs}]*");
        key.codePoints().forEach(point->expression.add(Pattern.quote(new String(Character.toChars(point)))));
        var matcher=Pattern.compile(expression.toString(),Pattern.CASE_INSENSITIVE|Pattern.UNICODE_CASE).matcher(text);
        List<Span> spans=new ArrayList<>();while(matcher.find())spans.add(new Span(matcher.start(),matcher.end()));return List.copyOf(spans);
    }
}
