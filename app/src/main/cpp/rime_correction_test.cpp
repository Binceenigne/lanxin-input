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
  auto edge = [](rime::SyllableGraph* graph, size_t start, size_t end, int id,
                 rime::SpellingType type = rime::kNormalSpelling, bool repaired = false) {
    auto& properties = graph->edges[start][end][id];
    properties.type = type; properties.is_correction = repaired;
  };
  rime::SyllableGraph compact;
  compact.input_length = compact.interpreted_length = 12;
  edge(&compact, 0, 4, 1); edge(&compact, 4, 6, 2); edge(&compact, 6, 12, 3);
  edge(&compact, 4, 6, 4, rime::kNormalSpelling, true);
  expect(modular_ime::HasLiteralSpellingWithAtMost(compact, 3), "equally compact literal sentence competes");
  expect(!modular_ime::HasLiteralSpellingWithAtMost(compact, 2), "literal syllable count is respected");
  expect(!modular_ime::HasLiteralSpellingWithAtMost(compact, 0), "empty word cannot establish literal preference");
  rime::Code literal_code; literal_code.push_back(1); literal_code.push_back(2); literal_code.push_back(3);
  expect(modular_ime::MinimumLiteralSyllables(compact) == 3 &&
         modular_ime::HasNormalLiteralPath(compact, literal_code, 12), "selected literal sentence proves its actual compact normal path");
  literal_code[1] = 4;
  expect(!modular_ime::HasNormalLiteralPath(compact, literal_code, 12), "a different corrected path cannot borrow literal evidence");
  rime::SyllableGraph fragmented;
  fragmented.input_length = fragmented.interpreted_length = 7;
  edge(&fragmented, 0, 2, 1); edge(&fragmented, 2, 3, 2); edge(&fragmented, 3, 7, 3);
  expect(!modular_ime::HasLiteralSpellingWithAtMost(fragmented, 2), "fragmented legal syllables do not ban real transposition");
  edge(&fragmented, 0, 3, 4, rime::kNormalSpelling, true);
  expect(!modular_ime::HasLiteralSpellingWithAtMost(fragmented, 2), "edited shortcut is not literal evidence");
  edge(&fragmented, 0, 3, 5, rime::kAbbreviation);
  expect(!modular_ime::HasLiteralSpellingWithAtMost(fragmented, 2), "abbreviated shortcut is not full spelling");
  edge(&fragmented, 0, 3, 6);
  expect(modular_ime::HasLiteralSpellingWithAtMost(fragmented, 2), "actual compact literal alternative is retained");
  fragmented.interpreted_length = 3;
  expect(!modular_ime::HasLiteralSpellingWithAtMost(fragmented, 2), "partial spelling cannot protect a whole sentence");
  rime::SyllableGraph continuation;
  continuation.input_length = continuation.interpreted_length = 13;
  edge(&continuation, 0, 4, 1); edge(&continuation, 4, 6, 2); edge(&continuation, 6, 12, 3);
  edge(&continuation, 12, 13, 4, rime::kAbbreviation);
  rime::Code prefix; prefix.push_back(1); prefix.push_back(2); prefix.push_back(3);
  size_t tail = 0;
  expect(modular_ime::HasLiteralInitialContinuation(continuation, prefix, &tail) && tail == 12,
         "confirmed word identifies only its actual final initial span");
  prefix.back() = 5;
  expect(!modular_ime::HasLiteralInitialContinuation(continuation, prefix), "unrelated dictionary entry cannot protect a continuation");
  prefix.back() = 3;
  continuation.edges[4][6][2].type = rime::kAbbreviation;
  expect(!modular_ime::HasLiteralInitialContinuation(continuation, prefix), "abbreviated prefix cannot turn an extra key into protected continuation");
  continuation.edges[4][6][2].type = rime::kNormalSpelling;
  continuation.edges[12][13][4].is_correction = true;
  expect(!modular_ime::HasLiteralInitialContinuation(continuation, prefix), "edited final edge is not an intentional initial");
  continuation.edges[12][13][4].is_correction = false;
  continuation.edges[12][13][4].type = rime::kNormalSpelling;
  expect(!modular_ime::HasLiteralInitialContinuation(continuation, prefix), "complete final syllable does not expand initial recall");
  expect(modular_ime::HasRepeatedFinalLetter("xihuann"), "adjacent repeated tail does not force continuation");
  expect(modular_ime::HasRepeatedFinalLetter("xi'huann"), "an earlier delimiter does not separate the repeated tail");
  expect(!modular_ime::HasRepeatedFinalLetter("xihuan'n"), "explicit final initial remains intentional");
  expect(!modular_ime::HasRepeatedFinalLetter("xieyiduanh"), "different final initial can continue an actual learned prefix");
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
