package campus.places;

import campus.map.CampusMap;
import campus.map.CampusMap.Building;
import campus.model.PlannerModel;
import java.nio.file.Path;
import java.util.*;

/** 공통 검색의 이름·별칭·메모·정렬·문자 위치와 지도 전환을 검증한다. */
public final class PlaceSearchServiceTest {
    private static CampusMap base;
    private static int passed,failed;
    private interface Check{void run()throws Exception;}
    private static void test(String name,Check run){try{run.run();passed++;System.out.println("PASS "+name);}catch(Throwable ex){failed++;System.out.println("FAIL "+name);ex.printStackTrace();}}
    private static void ok(boolean value,String text){if(!value)throw new AssertionError(text);}
    private static final class Fixture{
        final CampusMap map=base.copyBasePlaces();final PlannerModel model=new PlannerModel();
        final PlaceSearchService search=new PlaceSearchService(map,model);
        Building add(String id,String name){var point=base.buildings().get(0).center();Building building=new Building("pin:"+id,name,List.of(point),point);map.putPlace(building);return building;}
    }
    public static void main(String[] args)throws Exception{
        base=CampusMap.load(Path.of(args[0]));
        test("korean-partial-name-matches",()->{Fixture f=new Fixture();Building b=f.add("a","QA 공과 대학 1관");ok(f.search.search("공과대학1",false).stream().anyMatch(hit->hit.building().id().equals(b.id())),"partial Korean missing");});
        test("unicode-spaces-and-case-are-normalized",()->{Fixture f=new Fixture();f.add("a","QA 공과 대학 1관");ok(f.search.search("q a\u00a0공과\u3000대학1관",false).size()==1,"space normalization differs");});
        test("exact-name-precedes-favorite-prefix-match",()->{Fixture f=new Fixture();Building a=f.add("a","QA Central Library"),b=f.add("b","QA Central Library Annex");f.model.toggleFavorite(b.id());ok(f.search.search("qa central library",false).get(0).building().id().equals(a.id()),"favorite outranks exact match");});
        test("favorite-sorts-first-with-equal-match-quality",()->{Fixture f=new Fixture();f.add("a","QA동 1");Building b=f.add("b","QA동 2");f.model.toggleFavorite(b.id());ok(f.search.search("qa동",false).get(0).building().id().equals(b.id()),"favorite tie order missing");});
        test("renamed-building-keeps-original-name-search",()->{Fixture f=new Fixture();Building b=f.add("a","QA 옛 건물");f.map.putPlace(new Building(b.id(),"QA 새 이름",b.outline(),b.center()));var hit=f.search.search("옛건물",false).get(0);ok(hit.building().id().equals(b.id())&&hit.field()==PlaceSearchService.Field.ORIGINAL_NAME,"alias not found");});
        test("original-exact-match-precedes-displayed-prefix",()->{Fixture f=new Fixture();Building b=f.add("a","QA 원래");f.map.putPlace(new Building(b.id(),"QA 원래 증축",b.outline(),b.center()));ok(f.search.search("qa원래",false).get(0).field()==PlaceSearchService.Field.ORIGINAL_NAME,"original exact match lost");});
        test("memo-search-identifies-why-place-matched",()->{Fixture f=new Fixture();Building b=f.add("a","QA 강의관");f.model.setBuildingNote(b.id(),"보고서 제출은 QA자료함 앞");var hit=f.search.search("qa자료함").get(0);ok(hit.field()==PlaceSearchService.Field.NOTE&&hit.matchedText().contains("QA자료함"),"memo match missing");});
        test("class-and-route-name-search-excludes-memo-only-matches",()->{Fixture f=new Fixture();Building b=f.add("a","QA 강의관");f.model.setBuildingNote(b.id(),"유일한메모검색어");ok(f.search.search("유일한메모검색어",false).isEmpty(),"class picker uses memo as building name");});
        test("unnamed-options-hidden-but-explicit-memo-search-works",()->{Fixture f=new Fixture();Building b=f.add("a","이름없는 건물 · QA");f.model.setBuildingNote(b.id(),"QA숨은메모");ok(f.search.search("",false).stream().noneMatch(hit->hit.building().id().equals(b.id()))&&f.search.search("QA숨은메모").size()==1,"unnamed handling changed");});
        test("duplicate-names-retain-distinct-identities",()->{Fixture f=new Fixture();f.add("a","QA 같은 이름");f.add("b","QA 같은 이름");ok(f.search.exact("qa같은이름").size()==2,"ambiguous name collapsed");});
        test("exact-resolution-does-not-auto-link-partial-name",()->{Fixture f=new Fixture();f.add("a","QA 강의관");ok(f.search.exact("QA강의").isEmpty()&&f.search.exact("qa강의관").size()==1,"partial name became exact identity");});
        test("deleted-pin-disappears-without-rebuilding-service",()->{Fixture f=new Fixture();Building b=f.add("a","QA 지울 장소");f.search.search("QA지울");f.map.removePlace(b.id());ok(f.search.search("QA지울").isEmpty(),"stale cached place");});
        test("new-pin-is-found-by-the-same-service",()->{Fixture f=new Fixture();f.search.search("QA새핀");f.add("a","QA 새 핀");ok(f.search.search("QA새핀",false).size()==1,"new pin needs new search object");});
        test("context-switch-removes-old-map-and-memo-results",()->{Fixture f=new Fixture();f.add("a","QA 이전 학교");CampusMap next=base.copyBasePlaces();PlannerModel model=new PlannerModel();f.search.setContext(next,model);ok(f.search.search("QA이전학교").isEmpty(),"old context leaked");});
        test("highlight-spans-map-back-to-original-spaced-text",()->{String text="Q A\u3000공과 대학";var spans=PlaceSearchService.spans(text,"qa공과");ok(spans.size()==1&&text.substring(spans.get(0).start(),spans.get(0).end()).equals("Q A\u3000공과"),"highlight positions differ from search");});
        test("query-regex-symbols-are-literal",()->{Fixture f=new Fixture();f.add("a","QA [공학]* & <관>");ok(f.search.search("[공학]*",false).size()==1&&PlaceSearchService.spans("QA [공학]* & <관>","[공학]*").size()==1,"regex interpreted query");});
        test("all-occurrences-are-highlighted-and-blank-query-has-none",()->{ok(PlaceSearchService.spans("QAqaQA","qa").size()==3&&PlaceSearchService.spans("QA"," \u00a0").isEmpty(),"highlight occurrence handling failed");});
        test("no-results-null-building-and-many-matches-are-safe",()->{Fixture f=new Fixture();for(int i=0;i<20;i++)f.add("a"+i,"QA범위 "+i);ok(f.search.search("QA범위",false).size()==20&&f.search.search("절대없는검색QA123").isEmpty()&&!f.search.matchesName(null,"QA"),"result bounds or null handling wrong");});
        System.out.println("PLACE SEARCH RESULT: "+passed+" passed, "+failed+" failed");if(failed>0)System.exit(1);
    }
}
