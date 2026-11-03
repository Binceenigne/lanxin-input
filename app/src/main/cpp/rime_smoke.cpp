#include <rime_api.h>
#include "rime_bounded_correction.h"
#include <filesystem>
#include <iostream>
#include <string>
#include <vector>

namespace {
void Expect(bool passed, const std::string &label, int *failures) {
  if (!passed) {
    std::cerr << "FAIL " << label << '\n';
    ++*failures;
  }
}

void AddEdge(rime::SyllableGraph *graph, size_t start, size_t end, int id,
             rime::SpellingType type = rime::kNormalSpelling,
             const std::string &correction = {}) {
  rime::EdgeProperties properties;
  properties.type = type;
  properties.end_pos = end;
  properties.is_correction = !correction.empty();
  properties.tips = correction;
  graph->edges[start][end][id] = properties;
  graph->vertices[start] = rime::kNormalSpelling;
  graph->vertices[end] = rime::kNormalSpelling;
}

bool HasEdge(const rime::SyllableGraph &graph, size_t start, size_t end, int id) {
  auto a = graph.edges.find(start);
  if (a == graph.edges.end()) return false;
  auto b = a->second.find(end);
  return b != a->second.end() && b->second.count(id);
}

// Supplementary boundary fixtures; the candidate checks below use the real
// packaged dictionary and Octagram, never these small synthetic graph entries.
void CheckCorrectionBounds(const std::filesystem::path &directory,
                           int *failures) {
  rime::Prism prism(directory / "correction-boundary-fixture.prism.bin");
  const rime::Syllabary syllables{
      "a", "le", "lu", "lv", "lve", "me", "ne", "nv", "nve",
      "shai", "shang", "sheng", "shi", "zen", "zeng"};
  if (!prism.Build(syllables)) {
    Expect(false, "boundary fixture prism", failures);
    return;
  }
  auto contains = [&](const std::string &input, const std::string &wanted,
                      size_t consumed, char kind) {
    int id = -1;
    if (!prism.GetValue(wanted, &id)) return false;
    std::vector<rime::Prism::Match> matches;
    prism.CommonPrefixSearch(input, &matches);
    modular_ime::BoundedCorrectionSearch search(prism, input, true);
    search.expand(0, &matches);
    const auto* edit = search.edit(id, consumed);
    return edit && edit->kind == kind;
  };
  Expect(contains("znemele", "zen", 3, 't'), "bounded adjacent order", failures);
  Expect(contains("shnegqi", "sheng", 5, 't'), "bounded internal order", failures);
  Expect(contains("shebgqi", "sheng", 5, 's'), "mobile neighbor substitution", failures);
  Expect(contains("shngqi", "sheng", 4, 'i'), "missing raw length", failures);
  Expect(contains("shenggqi", "sheng", 6, 'd'), "repeated raw length", failures);
  Expect(!contains("zen", "zen", 3, 's'), "exact full syllable priority", failures);
  Expect(!contains("shang", "sheng", 5, 's'), "legal full priority", failures);
  Expect(!contains("z'ne", "zen", 3, 't'), "leading explicit boundary", failures);
  Expect(!contains("zn'e", "zen", 3, 't'), "internal explicit boundary", failures);
  Expect(!contains("zn9e", "zen", 3, 't'), "numeric boundary", failures);
  Expect(!contains("bzn", "zen", 3, 's'), "no consonant shorthand expansion", failures);
  Expect(!contains("lu", "lv", 2, 's'), "u and umlaut stay distinct", failures);
  Expect(!contains("v", "nv", 1, 'i'), "no standalone v mapping", failures);

  rime::SyllableGraph graph;
  graph.input_length = graph.interpreted_length = 4;
  AddEdge(&graph, 0, 3, 1); AddEdge(&graph, 3, 4, 2);
  AddEdge(&graph, 0, 4, 3, rime::kNormalSpelling,
          modular_ime::EditTag({'t', 2, 4, "ai"}));
  modular_ime::PruneBoundedCorrections("shia", "'", &graph);
  Expect(HasEdge(graph, 0, 3, 1) && HasEdge(graph, 0, 4, 3),
         "legal spelling and edited alternative both survive graph pruning", failures);
  rime::Code code; code.push_back(3);
  Expect(!modular_ime::IsBoundedCorrection(graph, code, 4),
         "single corrected character cannot suppress a literal sentence", failures);

  rime::SyllableGraph pair;
  AddEdge(&pair, 0, 2, 1, rime::kNormalSpelling,
          modular_ime::EditTag({'t', 1, 3, "ih", 3, -1.8}));
  AddEdge(&pair, 2, 6, 2, rime::kNormalSpelling,
          modular_ime::EditTag({'t', 1, 3, "ih", -3, -1.8}));
  code.clear(); code.push_back(1); code.push_back(2);
  Expect(modular_ime::ValidCorrectionPath(pair, code, 6), "paired cross joint is one edit", failures);
  Expect(modular_ime::CorrectionEnvelope(pair, code, 6, 0) == "1|1,3,t,ih",
         "paired cross joint has one exact edit marker", failures);
  AddEdge(&pair, 6, 9, 3, rime::kNormalSpelling,
          modular_ime::EditTag({'s', 7, 8, "n"}));
  code.push_back(3);
  Expect(!modular_ime::ValidCorrectionPath(pair, code, 9), "two errors exceed the bounded budget", failures);
}

struct Fixture {
  std::string raw;
  std::string wanted;
  std::string preedit;
  bool first = true;
};
} // namespace

int main(int argc, char **argv) {
  if (argc != 3) {
    std::cerr << "Usage: rime_smoke SHARED_DIR TEMP_USER_DIR\n";
    return 2;
  }
  std::filesystem::create_directories(argv[2]);
  int failures = 0;
  CheckCorrectionBounds(argv[2], &failures);
  auto api = rime_get_api();
  RIME_STRUCT(RimeTraits, traits);
  static const char *modules[] = {"default", "octagram", nullptr};
  traits.modules = modules;
  traits.shared_data_dir = argv[1];
  traits.user_data_dir = argv[2];
  traits.app_name = "rime.modulartest";
  traits.min_log_level = 3;
  traits.log_dir = "";
  api->setup(&traits);
  api->initialize(&traits);
  if (api->start_maintenance(true)) api->join_maintenance_thread();
  for (const auto &schema : {"modular_zh", "modular_t9", "modular_zh_private",
                             "modular_t9_private"}) {
    auto session = api->create_session();
    if (!api->select_schema(session, schema)) {
      Expect(false, std::string("schema ") + schema, &failures);
      api->destroy_session(session);
      continue;
    }
    const bool t9 = std::string(schema).find("t9") != std::string::npos;
    const auto fixtures = t9 ? std::vector<Fixture>{{"64426", "你好", "", false}}
        : std::vector<Fixture>{
            {"znemele", "怎么了", "zne'me'le"},
            {"ziajian", "再见", "zia'jian"}, {"pengyuo", "朋友", "peng'yuo"},
            {"xhiuan", "喜欢", "xh'iuan"}, {"shngqi", "生气", "shng'qi"},
            {"shengqii", "生气", "sheng'qii"}, {"ghuangkou", "窗口", "ghuang'kou"},
            {"zne'me'le", "怎么了", "zne'me'le"},
            {"shnegqi", "生气", "shneg'qi"},
            {"shneg'qi", "生气", "shneg'qi"},
            {"shebgqi", "生气", "shebg'qi"},
            {"shebg'qi", "生气", "shebg'qi"},
            {"zenmele", "怎么了", "zen'me'le"},
            {"shengqi", "生气", "sheng'qi"},
            {"shenqi", "神奇", "shen'qi"},
            {"shia", "是啊", "shi'a"}, {"shian", "", "shi'an", false},
            {"nihao", "你好", "ni'hao"},
            {"nhao", "你好", "", false}, {"nh", "你好", "", false},
            {"zhg", "中国", "", false},
            {"jjianceng", "", "j'jian'ceng", false},
            {"jjc", "", "j'j'c", false},
            {"j'jian'ceng", "", "j'jian'ceng", false},
            {"z'ne'me'le", "", "z'ne'me'le", false},
            {"nv", "女", "nü", false}, {"lv", "绿", "lü", false},
            {"nve", "虐", "nüe", false}, {"lve", "略", "lüe", false},
            {"xi'an", "西安", "xi'an", false},
            {"hedianreshui", "喝点热水", ""},
            {"hedianjishu", "核电技术", ""},
            {"qianhouduanliantiao", "前后端联调", ""},
            {"woxianghedianreshui", "我想喝点热水", ""}};
    for (const auto &fixture : fixtures) {
      api->clear_composition(session);
      for (char key : fixture.raw) api->process_key(session, key, 0);
      RIME_STRUCT(RimeContext, context);
      const std::string label = std::string(schema) + " / fixture " + fixture.raw;
      if (!api->get_context(session, &context)) {
        Expect(false, label + " context", &failures);
        continue;
      }
      int index = -1;
      for (int i = 0; i < context.menu.num_candidates; ++i)
        if (std::string(context.menu.candidates[i].text) == fixture.wanted) {
          index = i;
          break;
        }
      const std::string preedit = context.composition.preedit ? context.composition.preedit : "";
      // Only fixed test fixtures are printed; no production/user keystrokes enter this tool.
      std::cout << label << ": wanted_index=" << index << "; top="
                << (context.menu.num_candidates ? context.menu.candidates[0].text : "")
                << "; preedit=" << preedit << '\n';
      Expect(context.menu.num_candidates > 0, label + " real candidates", &failures);
      if (!fixture.wanted.empty()) {
        Expect(index >= 0, label + " real dictionary candidate", &failures);
        if (fixture.first) Expect(index == 0, label + " first candidate", &failures);
      }
      if (fixture.raw == "z'ne'me'le")
        for (int i = 0; i < context.menu.num_candidates; ++i)
          Expect(std::string(context.menu.candidates[i].text) != "怎么了",
                 label + " explicit syllable boundary", &failures);
      if (!fixture.preedit.empty())
        Expect(preedit == fixture.preedit, label + " preserves typed preedit", &failures);
      const char *raw = api->get_input(session);
      Expect(raw && fixture.raw == raw, label + " preserves actual keystrokes", &failures);
      api->free_context(&context);
      if (index >= 0) {
        Expect(api->select_candidate(session, index), label + " selection", &failures);
        RIME_STRUCT(RimeCommit, commit);
        if (api->get_commit(session, &commit)) {
          Expect(commit.text && fixture.wanted == commit.text, label + " real commit", &failures);
          api->free_commit(&commit);
        } else {
          Expect(false, label + " missing commit", &failures);
        }
      }
    }
    api->destroy_session(session);
  }
  api->finalize();
  return failures ? 1 : 0;
}
