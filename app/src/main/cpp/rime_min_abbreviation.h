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
// Prefer a single neighbor mistap to two fragmented abbreviation characters,
// but keep one legitimate abbreviation character ahead of a correction. Two
// DP states bound this added preference to one corrected letter per input.
using AdjacentEdges = std::set<std::tuple<size_t, size_t, rime::SyllableId>>;
inline void PreferMinimumAbbreviations(const std::string &input,
                                       const std::string &delimiters,
                                       rime::SyllableGraph *graph,
                                       const AdjacentEdges &adjacent = {}) {
  if (!graph || !graph->input_length || input.size() != graph->input_length ||
      graph->interpreted_length != graph->input_length)
    return;
  const size_t end = graph->interpreted_length,
               inf = (std::numeric_limits<size_t>::max)() / 4;
  using States = std::array<size_t, 2>;
  std::vector<States> forward(end + 1, States{inf, inf}),
      backward(end + 1, States{inf, inf});
  forward[0][0] = 0;
  backward[end][0] = 0;
  auto usable = [&](size_t start, size_t finish, rime::SyllableId id,
                    const rime::EdgeProperties &p) {
    return p.type != rime::kCompletion &&
           (!p.is_correction || adjacent.count({start, finish, id}));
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
        size_t correction = spelling.second.is_correction ? 1 : 0;
        for (size_t used = 0; used + correction < 2; ++used)
          if (forward[start.first][used] != inf)
            forward[finish.first][used + correction] = (std::min)(
                forward[finish.first][used + correction],
                forward[start.first][used] +
                    cost(start.first, finish.first, spelling.second));
      }
    }
  }
  // Exact complete paths remain untouched. If this bounded path search cannot
  // cover the input, retain Rime's existing correction/completion fallback.
  const size_t best = (std::min)(forward[end][0], forward[end][1]);
  if (best == inf || !best)
    return;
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
        size_t correction = spelling.second.is_correction ? 1 : 0;
        for (size_t used = 0; used + correction < 2; ++used)
          if (backward[finish.first][used] != inf)
            backward[start->first][used + correction] =
                (std::min)(backward[start->first][used + correction],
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
          size_t corrected = p.is_correction ? 1 : 0;
          for (size_t a = 0; a + corrected < 2; ++a)
            for (size_t b = 0; a + b + corrected < 2; ++b)
              if (forward[start->first][a] != inf &&
                  backward[finish->first][b] != inf &&
                  forward[start->first][a] +
                          cost(start->first, finish->first, p) +
                          backward[finish->first][b] ==
                      best)
                optimal = true;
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
