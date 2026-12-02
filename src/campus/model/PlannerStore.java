package campus.model;


import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;
import org.xml.sax.helpers.DefaultHandler;

/** UTF-8 XML storage. A failed load is reported so a damaged file is not replaced. */
public final class PlannerStore {
    private PlannerStore() { }

    public record NamedSchedule(String name, PlannerModel model) { }

    public static PlannerModel load(Path path) throws IOException {
        return read(path).model();
    }

    public static NamedSchedule loadProfileSchedule(Path path) throws IOException {
        NamedSchedule schedule = read(path);
        if (schedule.name().isBlank()) throw new IOException("시간표 이름이 없는 일정 파일입니다.");
        return schedule;
    }

    private static NamedSchedule read(Path path) throws IOException {
        if (Files.notExists(path)) {
            return new NamedSchedule("", new PlannerModel());
        }
        try (InputStream input = Files.newInputStream(path)) {
            Document document = newBuilder().parse(input);
            Element root = document.getDocumentElement();
            if (!"campus-planner".equals(root.getTagName())) {
                throw new IOException("개인 일정 파일 형식이 올바르지 않습니다.");
            }
            String version = root.getAttribute("version");
            if (!version.isEmpty() && !Set.of("1","2","3","4","5","6","7","8").contains(version)) {
                throw new IOException("지원하지 않는 개인 일정 파일 버전입니다: " + version);
            }
            PlannerModel model = new PlannerModel();
            Set<String> semesterIds = new HashSet<>();
            for (Element element : entries(root, "semesters", "semester")) {
                String id = requiredAttribute(element, "id");
                if (!semesterIds.add(id)) throw new IOException("중복된 학기 ID가 있습니다: " + id);
                model.putSemester(new Semester(id, requiredAttribute(element, "name"),
                        LocalDate.parse(requiredAttribute(element, "start")), LocalDate.parse(requiredAttribute(element, "end"))));
            }
            Set<String> eventIds = new HashSet<>();
            for (Element element : entries(root, "events", "event")) {
                String id = requiredAttribute(element, "id");
                if (!eventIds.add(id)) {
                    throw new IOException("중복된 일정 ID가 있습니다: " + id);
                }
                String weekday = element.getAttribute("weekday");
                String date = element.getAttribute("date");
                String category = element.getAttribute("category");
                String semesterId = element.getAttribute("semester");
                Semester semester = semesterId.isEmpty() ? null : model.semester(semesterId);
                if (!semesterId.isEmpty() && semester == null) {
                    if (Set.of("4","5","6","7","8").contains(version)) throw new IOException("일정의 학기를 찾을 수 없습니다: " + semesterId);
                    semester = Semester.legacy(semesterId);
                    model.putSemester(semester);
                }
                if (!Set.of("4","5","6","7","8").contains(version) && !"CLASS".equals(category)) semester = null;
                PlannerModel.Event event = new PlannerModel.Event(id,
                        requiredAttribute(element, "title"),
                        requiredAttribute(element, "buildingId"),
                        LocalTime.parse(requiredAttribute(element, "start")),
                        LocalTime.parse(requiredAttribute(element, "end")),
                        category.isEmpty() ? PlannerModel.Category.OTHER
                                : PlannerModel.Category.valueOf(category),
                        weekday.isEmpty() ? null : DayOfWeek.valueOf(weekday),
                        date.isEmpty() ? null : LocalDate.parse(date),
                        childText(element, "note"),
                        element.getAttribute("customCategory"),
                        element.getAttribute("customPlace"), semester);
                model.putEvent(event);
            }
            java.util.Map<String,String> courseLinks=new java.util.LinkedHashMap<>();
            for(Element element:entries(root,"course-links","link")){
                String eventId=requiredAttribute(element,"eventId");
                if(courseLinks.putIfAbsent(eventId,requiredAttribute(element,"courseId"))!=null)
                    throw new IOException("중복된 통합 수업 연결입니다: "+eventId);
            }
            model.restoreCourseLinks(courseLinks);
            for (Element element : entries(root, "favorites", "building")) {
                String id = requiredAttribute(element, "id");
                if (!model.isFavorite(id)) {
                    model.toggleFavorite(id);
                }
            }
            for (Element element : entries(root, "cancellations", "occurrence")) {
                String eventId = requiredAttribute(element, "eventId");
                LocalDate date = LocalDate.parse(requiredAttribute(element, "date"));
                // Keep older exceptions even when their date falls outside the newly assigned term.
                model.restoreCancellation(eventId, date);
            }
            for (Element element : entries(root, "day-notes", "day")) {
                model.setDayNote(LocalDate.parse(requiredAttribute(element, "date")),
                        element.getTextContent());
            }
            Set<String> namedBuildingIds = new HashSet<>();
            for (Element element : entries(root, "building-names", "building")) {
                String id = requiredAttribute(element, "id");
                if (!namedBuildingIds.add(id)) throw new IOException("중복된 건물 이름 ID가 있습니다: " + id);
                model.renameBuilding(id, requiredAttribute(element, "name"));
            }
            Set<String> notedBuildingIds = new HashSet<>();
            for (Element element : entries(root, "building-notes", "building")) {
                String id = requiredAttribute(element, "id");
                if (!notedBuildingIds.add(id)) throw new IOException("중복된 건물 메모 ID가 있습니다: " + id);
                model.setBuildingNote(id, element.getTextContent());
            }
            Set<String> pinIds = new HashSet<>();
            for (Element element : entries(root, "pins", "pin")) {
                String id = requiredAttribute(element, "id");
                if (!pinIds.add(id)) throw new IOException("중복된 핀 ID가 있습니다: " + id);
                model.putPin(new PlannerModel.Pin(id, requiredAttribute(element, "name"),
                        Double.parseDouble(requiredAttribute(element, "lat")),
                        Double.parseDouble(requiredAttribute(element, "lon"))));
            }
            Set<String> deadlineIds = new HashSet<>();
            for (Element element : entries(root, "deadlines", "deadline")) {
                String id = requiredAttribute(element, "id");
                if (!deadlineIds.add(id)) throw new IOException("중복된 마감 일정 ID가 있습니다: " + id);
                String completed = element.getAttribute("completed");
                if (!completed.isEmpty() && !"true".equals(completed) && !"false".equals(completed)) {
                    throw new IOException("마감 일정 완료 상태가 올바르지 않습니다: " + id);
                }
                String completedOn = element.getAttribute("completedOn");
                String priority = element.getAttribute("priority");
                String taskCategory = element.getAttribute("taskCategory");
                LocalDate date = LocalDate.parse(requiredAttribute(element, "date"));
                String plannerDate = element.getAttribute("plannerDate");
                String deadlineLinked = element.getAttribute("deadlineLinked");
                if (!deadlineLinked.isEmpty() && !"true".equals(deadlineLinked) && !"false".equals(deadlineLinked)) {
                    throw new IOException("마감기한 연동 상태가 올바르지 않습니다: " + id);
                }
                model.putDeadline(new PlannerModel.Deadline(id, requiredAttribute(element, "title"),
                        date, childText(element, "note"),
                        Boolean.parseBoolean(completed), completedOn.isEmpty() ? null : LocalDate.parse(completedOn),
                        priority.isEmpty() ? PlannerModel.TaskPriority.NORMAL : PlannerModel.TaskPriority.valueOf(priority),
                        plannerDate.isEmpty() ? date : LocalDate.parse(plannerDate), !"false".equals(deadlineLinked),
                        taskCategory.isEmpty() ? PlannerModel.TaskCategory.TODO : PlannerModel.TaskCategory.valueOf(taskCategory),
                        element.getAttribute("courseTitle"), readTaskTime(element),
                        element.hasAttribute("color") ? PlannerModel.TaskColor.valueOf(element.getAttribute("color")) : null));
            }
            return new NamedSchedule(root.hasAttribute("name") ? root.getAttribute("name") : root.getAttribute("friend"), model);
        } catch (ParserConfigurationException | SAXException | RuntimeException exception) {
            throw new IOException("개인 일정 파일을 읽을 수 없습니다. 기존 파일을 확인해 주세요.", exception);
        }
    }

    private static PlannerModel.TaskTime readTaskTime(Element element) {
        String start = element.getAttribute("plannedStart"), end = element.getAttribute("plannedEnd");
        if (start.isEmpty() && end.isEmpty()) return null;
        return new PlannerModel.TaskTime(LocalTime.parse(start), LocalTime.parse(end));
    }

    public static void save(Path path, PlannerModel model) throws IOException {
        save(path, model, true, "");
    }

    public static void saveSharedSchedule(Path path, PlannerModel model) throws IOException {
        save(path, model, false, "");
    }

    public static void saveProfileSchedule(Path path, NamedSchedule schedule) throws IOException {
        save(path, schedule.model(), true, schedule.name());
    }

    private static void save(Path path, PlannerModel model, boolean includeBuildingNotes, String name) throws IOException {
        Document document;
        try {
            document = newBuilder().newDocument();
        } catch (ParserConfigurationException exception) {
            throw new IOException("일정 저장 형식을 준비할 수 없습니다.", exception);
        }
        Element root = document.createElement("campus-planner");
        root.setAttribute("version", "8");
        if (!name.isBlank()) root.setAttribute("name", name);
        document.appendChild(root);
        // Capture schedules and their exceptions from the same consistent model state.
        synchronized (model) {
            Element semesters = append(document, root, "semesters");
            for (Semester semester : model.semesters()) {
                Element element = append(document, semesters, "semester");
                element.setAttribute("id", semester.id());
                element.setAttribute("name", semester.name());
                element.setAttribute("start", semester.start().toString());
                element.setAttribute("end", semester.end().toString());
            }
            Element events = append(document, root, "events");
            for (PlannerModel.Event event : model.events()) {
                Element element = append(document, events, "event");
                element.setAttribute("id", event.id());
                element.setAttribute("title", event.title());
                element.setAttribute("buildingId", event.buildingId());
                element.setAttribute("start", event.start().toString());
                element.setAttribute("end", event.end().toString());
                element.setAttribute("category", event.category().name());
                if (event.semester() != null) element.setAttribute("semester", event.semester().id());
                if (!event.customCategory().isEmpty()) element.setAttribute("customCategory", event.customCategory());
                if (!event.customPlace().isEmpty()) element.setAttribute("customPlace", event.customPlace());
                if (event.recurring()) {
                    element.setAttribute("weekday", event.weekday().name());
                } else {
                    element.setAttribute("date", event.date().toString());
                }
                append(document, element, "note").setTextContent(event.note());
            }
            Element courseLinks=append(document,root,"course-links");
            model.courseLinks().entrySet().stream().sorted(java.util.Map.Entry.comparingByKey()).forEach(entry->{
                Element link=append(document,courseLinks,"link");link.setAttribute("eventId",entry.getKey());link.setAttribute("courseId",entry.getValue());
            });
            Element favorites = append(document, root, "favorites");
            model.favorites().stream().sorted().forEach(id ->
                    append(document, favorites, "building").setAttribute("id", id));
            Element cancellations = append(document, root, "cancellations");
            model.cancellations().stream()
                    .sorted(java.util.Comparator.comparing(PlannerModel.Cancellation::eventId)
                            .thenComparing(PlannerModel.Cancellation::date))
                    .forEach(value -> {
                        Element element = append(document, cancellations, "occurrence");
                        element.setAttribute("eventId", value.eventId());
                        element.setAttribute("date", value.date().toString());
                    });
            Element notes = append(document, root, "day-notes");
            model.dayNotes().entrySet().stream().sorted(java.util.Map.Entry.comparingByKey())
                    .forEach(entry -> {
                        Element element = append(document, notes, "day");
                        element.setAttribute("date", entry.getKey().toString());
                        element.setTextContent(entry.getValue());
                    });
            Element names = append(document, root, "building-names");
            model.buildingNames().entrySet().stream().sorted(java.util.Map.Entry.comparingByKey())
                    .forEach(entry -> {
                        Element element = append(document, names, "building");
                        element.setAttribute("id", entry.getKey());
                        element.setAttribute("name", entry.getValue());
                    });
            if (includeBuildingNotes && !model.buildingNotes().isEmpty()) {
                Element buildingNotes = append(document, root, "building-notes");
                model.buildingNotes().entrySet().stream().sorted(java.util.Map.Entry.comparingByKey())
                        .forEach(entry -> {
                            Element element = append(document, buildingNotes, "building");
                            element.setAttribute("id", entry.getKey());
                            element.setTextContent(entry.getValue());
                        });
            }
            Element pins = append(document, root, "pins");
            for (PlannerModel.Pin pin : model.pins()) {
                Element element = append(document, pins, "pin");
                element.setAttribute("id", pin.id());
                element.setAttribute("name", pin.name());
                element.setAttribute("lat", Double.toString(pin.lat()));
                element.setAttribute("lon", Double.toString(pin.lon()));
            }
            Element deadlines = append(document, root, "deadlines");
            for (PlannerModel.Deadline deadline : model.allTasks()) {
                Element element = append(document, deadlines, "deadline");
                element.setAttribute("id", deadline.id());
                element.setAttribute("title", deadline.title());
                element.setAttribute("taskCategory", deadline.taskCategory().name());
                if (deadline.taskCategory() == PlannerModel.TaskCategory.ASSIGNMENT) {
                    element.setAttribute("courseTitle", deadline.courseTitle());
                }
                element.setAttribute("color", deadline.color().name());
                element.setAttribute("date", deadline.date().toString());
                if (deadline.plannedTime() != null) {
                    element.setAttribute("plannedStart", deadline.plannedTime().start().toString());
                    element.setAttribute("plannedEnd", deadline.plannedTime().end().toString());
                }
                if (!deadline.date().equals(deadline.plannerDate())) {
                    element.setAttribute("plannerDate", deadline.plannerDate().toString());
                }
                if (!deadline.deadlineLinked()) element.setAttribute("deadlineLinked", "false");
                element.setAttribute("completed", Boolean.toString(deadline.completed()));
                if (deadline.priority() != PlannerModel.TaskPriority.NORMAL) {
                    element.setAttribute("priority", deadline.priority().name());
                }
                if (deadline.completedOn() != null) {
                    element.setAttribute("completedOn", deadline.completedOn().toString());
                }
                append(document, element, "note").setTextContent(deadline.note());
            }
        }

        Path absolute = path.toAbsolutePath().normalize();
        Path parent = absolute.getParent();
        Files.createDirectories(parent);
        Path temporary = Files.createTempFile(parent, ".campus-planner-", ".tmp");
        try {
            TransformerFactory factory = TransformerFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET, "");
            Transformer transformer = factory.newTransformer();
            transformer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
            transformer.setOutputProperty(OutputKeys.INDENT, "yes");
            try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.WRITE,
                    StandardOpenOption.TRUNCATE_EXISTING)) {
                transformer.transform(new DOMSource(document),
                        new StreamResult(Channels.newOutputStream(channel)));
                channel.force(true);
            }
            try {
                Files.move(temporary, absolute, StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException exception) {
                Files.move(temporary, absolute, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (TransformerException | RuntimeException exception) {
            throw new IOException("개인 일정을 저장할 수 없습니다.", exception);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static DocumentBuilder newBuilder() throws ParserConfigurationException {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);
        DocumentBuilder builder = factory.newDocumentBuilder();
        builder.setErrorHandler(new DefaultHandler() {
            @Override
            public void error(SAXParseException exception) throws SAXException {
                throw exception;
            }

            @Override
            public void fatalError(SAXParseException exception) throws SAXException {
                throw exception;
            }
        });
        return builder;
    }

    private static Element append(Document document, Element parent, String name) {
        Element child = document.createElement(name);
        parent.appendChild(child);
        return child;
    }

    private static List<Element> children(Element parent, String name) {
        List<Element> result = new ArrayList<>();
        for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element element && name.equals(element.getTagName())) {
                result.add(element);
            }
        }
        return result;
    }

    private static List<Element> entries(Element root, String container, String entry) {
        List<Element> result = new ArrayList<>();
        for (Element group : children(root, container)) {
            result.addAll(children(group, entry));
        }
        return result;
    }

    private static String childText(Element parent, String name) {
        List<Element> children = children(parent, name);
        return children.isEmpty() ? "" : children.get(0).getTextContent();
    }

    private static String requiredAttribute(Element element, String name) throws IOException {
        String value = element.getAttribute(name);
        if (value.isBlank()) {
            throw new IOException("개인 일정에 필수 항목이 없습니다: " + name);
        }
        return value.strip();
    }
}
