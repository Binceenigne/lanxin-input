#ifndef MODULAR_IME_RIME_MIN_ABBREVIATION_H_
#define MODULAR_IME_RIME_MIN_ABBREVIATION_H_
#include <algorithm>
#include <array>
#include <limits>
#include <rime/algo/syllabifier.h>
#include <set>
#include <string>
#include <tuple>
#include <vector>
namespace modular_ime {
// Prefer a single neighbor mistap to two fragmented abbreviation characters.
// Keep the best legitimate shorthand path, and retain a best single-transposition
// alternative for the dictionary translator. Three DP states (none / neighbor /
// transposition) still permit only one bounded edit per complete input path.
using AdjacentEdges = std::set<std::tuple<size_t, size_t, rime::SyllableId>>;
inline void PreferMinimumAbbreviations(const std::string &input,
                                       const std::string &delimiters,
                                       rime::SyllableGraph *graph,
                                       const AdjacentEdges &adjacent = {},
                                       const AdjacentEdges &transposed = {}) {
  if (!graph || !graph->input_length || input.size() != graph->input_length ||
      graph->interpreted_length != graph->input_length)
    return;
  const size_t end = graph->interpreted_length,
               inf = (std::numeric_limits<size_t>::max)() / 4;
  using States = std::array<size_t, 3>;
  std::vector<States> forward(end + 1, States{inf, inf, inf}),
      backward(end + 1, States{inf, inf, inf});
  forward[0][0] = 0;
  backward[end][0] = 0;
  auto usable = [&](size_t start, size_t finish, rime::SyllableId id,
                    const rime::EdgeProperties &p) {
    return p.type != rime::kCompletion &&
           (!p.is_correction || adjacent.count({start, finish, id}));
  };
  auto kind = [&](size_t start, size_t finish, rime::SyllableId id,
                  const rime::EdgeProperties &p) -> size_t {
    return !p.is_correction ? 0 : transposed.count({start, finish, id}) ? 2 : 1;
  };
  auto cost = [&](size_t start, size_t finish,
                  const rime::EdgeProperties &p) -> size_t {
    if (p.is_correction)
      return 3;
    if (p.type != rime::kAbbreviation)
      return 0;
    size_t count = 0;
    for (size_t i = start; i < finish; ++i)
      if (delimiters.find(input[i]) == std::string::npos)
        ++count;
    return count * 2;
  };
  for (const auto &start : graph->edges) {
    if (start.first >= end)
      continue;
    for (const auto &finish : start.second) {
      if (finish.first <= start.first || finish.first > end)
        continue;
      for (const auto &spelling : finish.second) {
        if (!usable(start.first, finish.first, spelling.first, spelling.second))
          continue;
        size_t correction = kind(start.first, finish.first, spelling.first,
                                 spelling.second);
        for (size_t used = 0; used < 3; ++used)
          if (!(used && correction) && forward[start.first][used] != inf)
            forward[finish.first][used | correction] = (std::min)(
                forward[finish.first][used | correction],
                forward[start.first][used] +
                    cost(start.first, finish.first, spelling.second));
      }
    }
  }
  // If this bounded path search cannot cover the input, retain Rime's existing
  // correction/completion fallback.
  const size_t best_existing = (std::min)(forward[end][0], forward[end][1]);
  const size_t best_transposed = forward[end][2];
  const size_t best = (std::min)(best_existing, best_transposed);
  if (best == inf)
    return;
  if (!best_existing) {
    // A full exact path may use shorter syllables than a proposed swap. Keep
    // that segmentation ahead of the new correction as well as exact matches
    // of the same length. Existing neighbor-correction behavior stays intact.
    for (const auto &[start_pos, finish_pos, id] : transposed) {
      auto start = graph->edges.find(start_pos);
      if (start == graph->edges.end())
        continue;
      auto finish = start->second.find(finish_pos);
      if (finish == start->second.end())
        continue;
      auto spelling = finish->second.find(id);
      if (spelling != finish->second.end() && spelling->second.is_correction)
        finish->second.erase(spelling);
      if (finish->second.empty())
        start->second.erase(finish);
      if (start->second.empty()) {
        if (start_pos != end)
          graph->vertices.erase(start_pos);
        graph->edges.erase(start);
      }
    }
    return;
  }
  // A swapped syllable can also parse as one initial plus a valid full syllable.
  // Do not delete that valid shorthand, and do not globally lower correction
  // cost: preserve its best transposed alternative alongside the existing best.
  for (auto start = graph->edges.rbegin(); start != graph->edges.rend();
       ++start) {
    if (start->first >= end)
      continue;
    for (const auto &finish : start->second) {
      if (finish.first <= start->first || finish.first > end)
        continue;
      for (const auto &spelling : finish.second) {
        if (!usable(start->first, finish.first, spelling.first,
                    spelling.second))
          continue;
        size_t correction = kind(start->first, finish.first, spelling.first,
                                 spelling.second);
        for (size_t used = 0; used < 3; ++used)
          if (!(used && correction) && backward[finish.first][used] != inf)
            backward[start->first][used | correction] =
                (std::min)(backward[start->first][used | correction],
                           cost(start->first, finish.first, spelling.second) +
                               backward[finish.first][used]);
      }
    }
  }
  for (auto start = graph->edges.begin(); start != graph->edges.end();) {
    for (auto finish = start->second.begin(); finish != start->second.end();) {
      for (auto spelling = finish->second.begin();
           spelling != finish->second.end();) {
        const auto &p = spelling->second;
        bool optimal = false;
        if (start->first < end && finish->first <= end) {
          size_t corrected = kind(start->first, finish->first, spelling->first, p);
          for (size_t a = 0; a < 3; ++a)
            for (size_t b = 0; b < 3; ++b)
              if ((a != 0) + (b != 0) + (corrected != 0) <= 1 &&
                  forward[start->first][a] != inf &&
                  backward[finish->first][b] != inf) {
                size_t total = forward[start->first][a] +
                               cost(start->first, finish->first, p) +
                               backward[finish->first][b];
                if (total == ((a | b | corrected) == 2 ? best_transposed
                                                       : best_existing))
                  optimal = true;
              }
        }
        if (usable(start->first, finish->first, spelling->first, p) && !optimal)
          spelling = finish->second.erase(spelling);
        else
          ++spelling;
      }
      if (finish->second.empty())
        finish = start->second.erase(finish);
      else
        ++finish;
    }
    if (start->second.empty()) {
      if (start->first != end)
        graph->vertices.erase(start->first);
      start = graph->edges.erase(start);
    } else
      ++start;
  }
}
} // namespace modular_ime
#endif
