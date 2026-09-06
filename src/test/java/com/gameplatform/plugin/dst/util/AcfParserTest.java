package com.gameplatform.plugin.dst.util;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link AcfParser} 单测：解析、合并、格式化（直译 DMP utils/acf.go 行为）。
 */
class AcfParserTest {

    private static final String SAMPLE_ACF = """
            "AppWorkshop"
            {
            \t"appid"\t\t"322330"
            \t"sizeonhdisk"\t\t"12345678"
            \t"LastUpdated"\t\t"1700000000"
            \t"WorkshopItemsInstalled"
            \t{
            \t\t"111111111"
            \t\t{
            \t\t\t"timeupdated"\t\t"1700000001"
            \t\t}
            \t}
            }
            """;

    @Test
    void parse_andGetWorkshopItemsInstalled() {
        AcfParser parser = AcfParser.parse(SAMPLE_ACF);
        AcfParser.Node node = parser.getWorkshopItemsInstalled("111111111");
        assertThat(node.getName()).isEqualTo("111111111");
        assertThat(node.getList()).containsEntry("timeupdated", "1700000001");
    }

    @Test
    void getWorkshopItemsInstalled_missingIdThrows() {
        AcfParser parser = AcfParser.parse(SAMPLE_ACF);
        assertThatThrownBy(() -> parser.getWorkshopItemsInstalled("999999999"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void addWorkshopItemsInstalled_appendsAndReplaces() {
        AcfParser parser = AcfParser.parse(SAMPLE_ACF);

        // 追加新 mod
        AcfParser.Node fresh = newAcfNode("222222222", "1700000002");
        parser.addWorkshopItemsInstalled(fresh);
        List<String> formatted = parser.format();
        String text = String.join("\n", formatted);
        assertThat(text).contains("\"111111111\"", "\"222222222\"");

        // 同 ID 再合并：替换而非重复
        AcfParser.Node updated = newAcfNode("222222222", "1799999999");
        parser.addWorkshopItemsInstalled(updated);
        List<String> again = parser.format();
        long count = again.stream().filter(l -> l.contains("\"222222222\"")).count();
        assertThat(count).isEqualTo(1);
        assertThat(String.join("\n", again)).contains("\"1799999999\"");
    }

    @Test
    void format_structureMatchesGameLayout() {
        List<String> formatted = AcfParser.parse(SAMPLE_ACF).format();
        assertThat(formatted.get(0)).isEqualTo("\"AppWorkshop\"");
        assertThat(formatted.get(1)).isEqualTo("{");
        assertThat(formatted).contains("\t\"appid\"\t\t\"322330\"");
        assertThat(formatted).contains("\t\"WorkshopItemsInstalled\"");
        assertThat(formatted.get(formatted.size() - 1)).isEqualTo("}");
        // 格式化结果可再次解析（往返稳定）
        AcfParser reparsed = AcfParser.parse(String.join("\n", formatted));
        assertThat(reparsed.getWorkshopItemsInstalled("111111111").getList())
                .containsEntry("timeupdated", "1700000001");
    }

    @Test
    void parse_malformedContentThrows() {
        // 花括号不匹配：解析时即抛
        assertThatThrownBy(() -> AcfParser.parse("\"AppWorkshop\"\n{\n\"appid\"\t\t\"1\"\n"))
                .isInstanceOf(IllegalArgumentException.class);
        // 根名不是 AppWorkshop：解析通过，访问子树时惰性抛
        AcfParser parser = AcfParser.parse("\"NotAppWorkshop\"\n{\n}\n");
        assertThatThrownBy(parser::format).isInstanceOf(IllegalArgumentException.class);
    }

    private static AcfParser.Node newAcfNode(String modId, String timeUpdated) {
        // 通过解析构造（Node 构造器包级私有，借 format/parse 管道生成标准节点）
        String acf = "\"AppWorkshop\"\n{\n\t\"appid\"\t\t\"322330\"\n"
                + "\t\"WorkshopItemsInstalled\"\n\t{\n"
                + "\t\t\"" + modId + "\"\n\t\t{\n"
                + "\t\t\t\"timeupdated\"\t\t\"" + timeUpdated + "\"\n\t\t}\n\t}\n}";
        return AcfParser.parse(acf).getWorkshopItemsInstalled(modId);
    }
}
