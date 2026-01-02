package crawler.coverage;

import crawler.util.TypeUtils;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class JacocoReader {
    private JacocoReader() {
    }

    public static List<Map<String, Object>> read(Path path) {
        if (path == null || !Files.exists(path)) {
            return List.of();
        }
        List<Map<String, Object>> results = new ArrayList<>();
        try {
            Document doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(path.toFile());
            NodeList packages = doc.getElementsByTagName("package");
            for (int i = 0; i < packages.getLength(); i++) {
                Element pkg = (Element) packages.item(i);
                String pkgName = pkg.getAttribute("name").replace("/", ".");
                NodeList classes = pkg.getElementsByTagName("class");
                for (int j = 0; j < classes.getLength(); j++) {
                    Element clazz = (Element) classes.item(j);
                    String className = clazz.getAttribute("name").replace("/", ".");
                    String module = !className.isEmpty() ? className : pkgName;
                    NodeList counters = clazz.getElementsByTagName("counter");
                    Element lineCounter = null;
                    for (int k = 0; k < counters.getLength(); k++) {
                        Element counter = (Element) counters.item(k);
                        if ("LINE".equals(counter.getAttribute("type"))) {
                            lineCounter = counter;
                            break;
                        }
                    }
                    if (lineCounter == null) {
                        continue;
                    }
                    int missed = TypeUtils.toInt(lineCounter.getAttribute("missed"), 0);
                    int covered = TypeUtils.toInt(lineCounter.getAttribute("covered"), 0);
                    int total = missed + covered;
                    double pct = total > 0 ? (covered / (double) total) * 100.0 : 0.0;
                    Map<String, Object> entry = new HashMap<>();
                    entry.put("module", module);
                    entry.put("lines_total", total);
                    entry.put("lines_covered", covered);
                    entry.put("coverage_pct", roundTwo(pct));
                    results.add(entry);
                }
            }
        } catch (Exception exc) {
            return List.of();
        }
        return results;
    }

    private static double roundTwo(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
