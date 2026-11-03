// SPDX-License-Identifier: GPL-3.0-or-later
// Explicit native-test target only. All printed input is this fixed public fixture.
#include "rime_bounded_correction.h"
#include <rime/dict/corrector.h>
#include <iostream>

int main(int argc, char** argv) {
  if (argc != 2) { std::cerr << "Usage: rime_correction_test VERIFIED_PRISM\n"; return 2; }
  rime::Prism prism{rime::path{std::string{argv[1]}}};
  if (!prism.Load()) return 2;
  rime::NearSearchCorrector enabled;
  int failures = 0;
  for (const auto& raw : {"shia", "jinjianceng", "jintiantianqihenhaowomenyiquchifan", "shebgqi", "xhiuan", "shengqii", "znemele"}) {
    rime::Syllabifier syllabifier("'", true, true); syllabifier.EnableCorrection(&enabled);
    rime::SyllableGraph graph; syllabifier.BuildSyllableGraph(raw, prism, &graph);
    const bool full = modular_ime::HasCompleteLiteralSpelling(graph);
    std::cout << raw << " literal=" << full << " end=" << graph.interpreted_length << '\n';
    const std::string value(raw);
    if ((value == "shia" || value == "jinjianceng" || value.size() > 25) && !full) ++failures;
  }
  auto expect = [&](bool ok, const char* label) { if (!ok) { ++failures; std::cerr << "FAIL " << label << '\n'; } };
  expect(modular_ime::CorrectionNeighbors('g', false).find('c') != std::string::npos, "mobile G/C geometry");
  expect(modular_ime::CorrectionNeighbors('g', true).find('c') == std::string::npos, "PC geometry independence");
  auto edit = [&](const std::string& raw, const std::string& canonical, size_t consumed, char kind) {
    int id; if (!prism.GetValue(canonical, &id)) return false;
    std::vector<rime::Prism::Match> matches; prism.CommonPrefixSearch(raw, &matches);
    modular_ime::BoundedCorrectionSearch search(prism, raw, true); search.expand(0, &matches);
    auto found = search.edit(id, consumed); return found && found->kind == kind;
  };
  expect(edit("shebgqi", "sheng", 5, 's'), "neighbor length mapping");
  expect(edit("shngqi", "sheng", 4, 'i'), "missing length mapping");
  expect(edit("shenggqi", "sheng", 6, 'd'), "repeat length mapping");
  expect(edit("shnegqi", "sheng", 5, 't'), "transpose length mapping");
  expect(!edit("nu", "ni", 2, 's'), "legal short syllable guard");
  expect(!edit("bzn", "ban", 3, 's'), "consonant shorthand guard");
  expect(!edit("zn'e", "zen", 3, 't'), "explicit delimiter boundary");
  std::cout << "failures=" << failures << '\n';
  return failures ? 1 : 0;
}
