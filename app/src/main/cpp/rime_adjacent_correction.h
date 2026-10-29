#ifndef MODULAR_IME_RIME_ADJACENT_CORRECTION_H_
#define MODULAR_IME_RIME_ADJACENT_CORRECTION_H_
#include "rime_min_abbreviation.h"
#include "rime_correction_weights.h"
#include <cmath>
#include <functional>
#include <map>
#include <rime/dict/prism.h>
#include <set>
#include <string>
#include <string_view>
#include <tuple>
#include <vector>
namespace modular_ime {
// Runtime edge metadata only; not persisted, displayed, or copied into input logs.
inline const std::string kAdjacentCorrectionTag = "modular-ime:single-adjacent";
inline const std::string kTranspositionCorrectionTag =
    "modular-ime:single-transposition";
// Staggered QWERTY centers. No word, phrase, or user text chooses these neighbors.
inline std::vector<char> QwertyNeighbors(char key) {
  const std::string rows[] = {"qwertyuiop", "asdfghjkl", "zxcvbnm"};
  const double offsets[] = {0, .25, .75};
  int row = -1;
  double x = 0;
  for (int r = 0; r < 3; ++r) {
    auto p = rows[r].find(key);
    if (p != std::string::npos) {
      row = r;
      x = p + offsets[r];
      break;
    }
  }
  std::vector<char> result;
  if (row < 0)
    return result;
  for (int r = 0; r < 3; ++r)
    for (size_t p = 0; p < rows[r].size(); ++p) {
      double dx = std::abs(x - (p + offsets[r]));
      if (rows[r][p] != key &&
          ((r == row && dx <= 1.01) || (std::abs(r - row) == 1 && dx <= .76)))
        result.push_back(rows[r][p]);
    }
  return result;
}
inline std::vector<rime::Prism::Match>
AdjacentFullSyllables(
    std::string_view input, rime::Prism &prism,
    std::set<std::pair<int, size_t>> *transpositions = nullptr,
    std::map<std::pair<int, size_t>, double> *boosts = nullptr) {
  // Cache the thread-local session once per syllable vertex, not per prism hit.
  const auto *weights=active_correction_weights;
  const bool learning=boosts&&weights&&!weights->empty();
  // One neighbor substitution OR one adjacent-letter transposition, inside one
  // genuine complete 3–6-letter syllable. Preserve pure consonant shorthand and
  // never cross an explicit delimiter or a numeric key.
  size_t length = 0;
  while (length < input.size() && length < 6 && input[length] >= 'a' &&
         input[length] <= 'z')
    ++length;
  if (length < 3)
    return {};
  std::vector<rime::Prism::Match> exact;
  prism.CommonPrefixSearch(input.substr(0, length), &exact);
  std::set<size_t> full_lengths;
  for (const auto &match : exact)
    for (auto a = prism.QuerySpelling(match.value); !a.exhausted(); a.Next())
      if (a.properties().type == rime::kNormalSpelling &&
          !a.properties().is_correction) {
        full_lengths.insert(match.length);
        break;
      }
  // A valid exact syllable at the same length wins before either expansion.
  std::map<std::pair<int, size_t>, rime::Prism::Match> found;
  auto collect = [&](const std::string &trial, size_t changed_end,
                     bool transposed, char first, char second) {
    std::vector<rime::Prism::Match> matches;
    prism.CommonPrefixSearch(trial, &matches);
    for (const auto &match : matches) {
      if (match.length < 3 || full_lengths.count(match.length) ||
          changed_end > match.length ||
          input.substr(0, match.length).find_first_of("aeiouv") ==
              std::string::npos)
        continue;
      for (auto a = prism.QuerySpelling(match.value); !a.exhausted(); a.Next())
        if (a.properties().type == rime::kNormalSpelling &&
            !a.properties().is_correction) {
          found[{match.value, match.length}] = match;
          if (transposed && transpositions)
            transpositions->insert({match.value, match.length});
          if(learning) {
            const double boost=weights->boost(transposed?'t':'s',first,second);
            if(boost>0)(*boosts)[{match.value,match.length}]=(std::max)((*boosts)[{match.value,match.length}],boost);
          }
          break;
        }
    }
  };
  for (size_t changed = 0; changed < length; ++changed)
    for (char replacement : QwertyNeighbors(input[changed])) {
      std::string trial(input.substr(0, length));
      trial[changed] = replacement;
      collect(trial, changed + 1, false, input[changed], replacement);
    }
  // At most five extra prism lookups per vertex; no insertion, deletion, second
  // edit, cross-syllable swap, or replacement-plus-swap is generated here.
  for (size_t changed = 0; changed + 1 < length; ++changed) {
    if (input[changed] == input[changed + 1])
      continue;
    std::string trial(input.substr(0, length));
    std::swap(trial[changed], trial[changed + 1]);
    collect(trial, changed + 2, true, input[changed], input[changed+1]);
  }
  std::vector<rime::Prism::Match> result;
  for (const auto &item : found)
    result.push_back(item.second);
  return result;
}
inline bool HasSingleAdjacentCorrection(const rime::SyllableGraph &graph,
                                        const rime::Code &code, size_t end) {
  // Keep an existing whole dictionary word ahead of generated sentences only
  // when its complete path contains exactly one of our bounded corrections.
  if (code.empty() || code.size() > 64)
    return false;
  std::set<std::tuple<size_t, size_t, size_t>> failed;
  std::function<bool(size_t, size_t, size_t)> visit =
      [&](size_t depth, size_t position, size_t corrections) {
        if (depth == code.size())
          return position == end && corrections == 1;
        if (failed.count({depth, position, corrections}))
          return false;
        auto start = graph.edges.find(position);
        if (start == graph.edges.end())
          return false;
        for (const auto &finish : start->second) {
          if (finish.first > end)
            continue;
          auto found = finish.second.find(code[depth]);
          if (found == finish.second.end())
            continue;
          const auto &properties = found->second;
          size_t extra = properties.is_correction ? 1 : 0;
          if (extra && properties.tips != kAdjacentCorrectionTag &&
              properties.tips != kTranspositionCorrectionTag)
            continue;
          if (corrections + extra < 2 &&
              visit(depth + 1, finish.first, corrections + extra))
            return true;
        }
        failed.insert({depth, position, corrections});
        return false;
      };
  return visit(0, 0, 0);
}
} // namespace modular_ime
#endif
