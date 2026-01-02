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

public final class PyCoverageReader {
    private PyCoverageReader() {
    }

    public static List<Map<String, Object>> read(Path path) {
        if (path == null || !Files.exists(path)) {
            return List.of();
        }
        List<Map<String, Object>> results = new ArrayList<>();
        try {
            Document doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(path.toFile());
            NodeList classes = doc.getElementsByTagName("class");
            for (int i = 0; i < classes.getLength(); i++) {
                Element cls = (Element) classes.item(i);
                String filename = cls.getAttribute("filename");
                if (filename == null) {
                    continue;
                }
                String module = filename.replace("/", ".");
                if (module.endsWith(".py")) {
                    module = module.substring(0, module.length() - 3);
                }
                Element lines = null;
                NodeList linesNodes = cls.getElementsByTagName("lines");
                if (linesNodes.getLength() > 0) {
                    lines = (Element) linesNodes.item(0);
                }
                if (lines == null) {
                    continue;
                }
                NodeList lineNodes = lines.getElementsByTagName("line");
                int total = 0;
                int covered = 0;
                for (int j = 0; j < lineNodes.getLength(); j++) {
                    Element line = (Element) lineNodes.item(j);
                    total += 1;
                    int hits = TypeUtils.toInt(line.getAttribute("hits"), 0);
                    if (hits > 0) {
                        covered += 1;
                    }
                }
                double pct = total > 0 ? (covered / (double) total) * 100.0 : 0.0;
                Map<String, Object> entry = new HashMap<>();
                entry.put("module", module);
                entry.put("lines_total", total);
                entry.put("lines_covered", covered);
                entry.put("coverage_pct", roundTwo(pct));
                results.add(entry);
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
