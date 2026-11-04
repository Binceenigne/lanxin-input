// SPDX-License-Identifier: GPL-3.0-or-later
#ifndef MODULAR_IME_BOUNDED_CORRECTION_H_
#define MODULAR_IME_BOUNDED_CORRECTION_H_
#include "rime_min_abbreviation.h"
#include "rime_correction_weights.h"
#include <array>
#include <charconv>
#include <cmath>
#include <limits>
#include <map>
#include <rime/dict/prism.h>
#include <set>
#include <string>
#include <string_view>
#include <tuple>
#include <vector>

namespace modular_ime {
// Decoder-session state, never input history. JNI owns the ordered scope.
inline thread_local bool physical_correction_keyboard = false;
struct CorrectionKeyboardScope {
  bool previous;
  explicit CorrectionKeyboardScope(bool physical) : previous(physical_correction_keyboard) {
    physical_correction_keyboard = physical;
  }
  ~CorrectionKeyboardScope() { physical_correction_keyboard = previous; }
};

inline const std::string& CorrectionNeighbors(char key, bool physical) {
  static const auto tables = [] {
    std::array<std::array<std::string, 26>, 2> result;
    const std::string rows[] = {"qwertyuiop", "asdfghjkl", "zxcvbnm"};
    for (int layout = 0; layout < 2; ++layout) {
      const double offsets[3] = {0, layout ? .25 : .5, layout ? .75 : 1.5};
      for (int row = 0; row < 3; ++row) for (size_t i = 0; i < rows[row].size(); ++i)
        for (int other = 0; other < 3; ++other) for (size_t j = 0; j < rows[other].size(); ++j) {
          const auto dx = std::abs(i + offsets[row] - (j + offsets[other]));
          const auto limit = layout ? .76 : 1.01;
          if (rows[row][i] != rows[other][j] &&
              ((row == other && dx <= 1.01) || (std::abs(row - other) == 1 && dx <= limit)))
            result[layout][rows[row][i] - 'a'] += rows[other][j];
        }
    }
    return result;
  }();
  static const std::string empty;
  return key >= 'a' && key <= 'z' ? tables[physical ? 1 : 0][key - 'a'] : empty;
}

struct CorrectionEdit {
  char kind = 0; // s substitution, t adjacent transpose, i missing, d extra/repeat
  size_t start = 0, end = 0;
  std::string replacement;
  int cross = 0; // +boundary+1 starts a cross-syllable swap; negative finishes it
  double credibility = -4.605170185988091;
};
inline std::string EditTag(const CorrectionEdit& edit) {
  return "me1:" + std::string(1, edit.kind) + ":" + std::to_string(edit.start) + ":" +
         std::to_string(edit.end) + ":" + edit.replacement + ":" + std::to_string(edit.cross);
}
inline bool ReadEdit(std::string_view tag, CorrectionEdit* edit) {
  if (tag.size() < 12 || tag.substr(0, 4) != "me1:" || tag[5] != ':') return false;
  if (std::string_view("stid").find(tag[4]) == std::string_view::npos) return false;
  size_t a = tag.find(':', 6), b = a == tag.npos ? a : tag.find(':', a + 1);
  size_t c = b == tag.npos ? b : tag.find(':', b + 1);
  if (c == tag.npos) return false;
  CorrectionEdit value; value.kind = tag[4];
  auto number = [](std::string_view s, auto& result) {
    auto parsed = std::from_chars(s.data(), s.data() + s.size(), result);
    return parsed.ec == std::errc() && parsed.ptr == s.data() + s.size();
  };
  if (!number(tag.substr(6, a - 6), value.start) || !number(tag.substr(a + 1, b - a - 1), value.end) ||
      !number(tag.substr(c + 1), value.cross) || value.end < value.start) return false;
  value.replacement = tag.substr(b + 1, c - b - 1);
  *edit = std::move(value); return true;
}

/** One-edit trie traversal; no enumeration of words and no per-key variant index.
 * Canonical targets must be genuine normal spellings in the actual loaded prism.
 * Original consumption lengths remain on edges, including insertions/deletions.
 */
class BoundedCorrectionSearch {
  using Key = std::pair<int, size_t>;
  struct Hit { rime::Prism::Match match; CorrectionEdit edit; };
  rime::Prism& prism_;
  const std::string& input_;
  bool enabled_;
  size_t begin_ = 0;
  std::map<Key, CorrectionEdit> edits_;
  std::map<size_t, std::vector<Hit>> carried_;
  bool normal(int value) {
    for (auto a = prism_.QuerySpelling(value); !a.exhausted(); a.Next())
      if (a.properties().type == rime::kNormalSpelling && !a.properties().is_correction) return true;
    return false;
  }
  static bool letter(char c) { return c >= 'a' && c <= 'z'; }
  int step(size_t node, char c, size_t* next) {
    size_t pos = 0; *next = node;
    return prism_.trie().traverse(&c, *next, pos, 1);
  }
  void add(int value, size_t consumed, const CorrectionEdit& edit) {
    if (consumed < 2 || !normal(value)) return;
    auto key = Key{value, consumed}; auto found = edits_.find(key);
    if (found == edits_.end() || edit.credibility > found->second.credibility) edits_[key] = edit;
  }
  void walk(std::string_view raw, size_t node, size_t at, size_t depth,
            const CorrectionEdit& edit, int terminal = -1) {
    if (edit.kind && depth >= 2 && terminal >= 0) add(terminal, at, edit);
    if (!edit.kind && depth >= 2 && terminal >= 0 && at < raw.size()) {
      CorrectionEdit e{'d', begin_ + at, begin_ + at + 1, ""};
      e.credibility = at && raw[at] == raw[at - 1] ? -3.2 : -5.2;
      e.credibility += CorrectionBoost('d', raw[at], at ? raw[at-1] : raw[at]);
      add(terminal, at + 1, e);
    }
    if (depth >= 6 || at > raw.size()) return;
    if (at < raw.size()) {
      size_t next; int value = step(node, raw[at], &next);
      if (value != -2) walk(raw, next, at + 1, depth + 1, edit, value);
    }
    if (edit.kind) return;
    if (at < raw.size()) {
      for (char replacement : CorrectionNeighbors(raw[at], physical_correction_keyboard)) {
        size_t next; int value = step(node, replacement, &next);
        if (value != -2) {
          CorrectionEdit e{'s', begin_ + at, begin_ + at + 1, std::string(1, replacement)};
          e.credibility += CorrectionBoost('s', raw[at], replacement);
          walk(raw, next, at + 1, depth + 1, e, value);
        }
      }
      // An extra source character advances the raw caret, not the canonical trie.
      if (raw.size() > 2) {
        CorrectionEdit e{'d', begin_ + at, begin_ + at + 1, ""};
        const bool repeated = (at && raw[at] == raw[at - 1]) || (at + 1 < raw.size() && raw[at] == raw[at + 1]);
        e.credibility = repeated ? -3.2 : -5.2;
        e.credibility += CorrectionBoost('d', raw[at], at ? raw[at-1] : at+1<raw.size()?raw[at+1]:raw[at]);
        walk(raw, node, at + 1, depth, e, terminal);
      }
      if (at + 1 < raw.size() && raw[at] != raw[at + 1]) {
        size_t middle, next; int first = step(node, raw[at + 1], &middle);
        if (first != -2) {
          int value = step(middle, raw[at], &next);
          if (value != -2) {
            CorrectionEdit e{'t', begin_ + at, begin_ + at + 2, std::string{raw[at + 1], raw[at]}};
            e.credibility = -3.6 + CorrectionBoost('t', raw[at], raw[at + 1]);
            walk(raw, next, at + 2, depth + 2, e, value);
          }
        }
      }
    }
    // A missing character consumes no raw character. The inserted glyph is bounded
    // by the real trie and the same single-edit budget as all other operations.
    for (char replacement = 'a'; replacement <= 'z'; ++replacement) {
      size_t next; int value = step(node, replacement, &next);
      if (value != -2) {
        CorrectionEdit e{'i', begin_ + at, begin_ + at, std::string(1, replacement)};
        e.credibility = -4.4;
        e.credibility += CorrectionBoost('i', at ? raw[at-1] : raw.empty()?replacement:raw.front(), replacement);
        walk(raw, next, at, depth + 1, e, value);
      }
    }
  }
 public:
  BoundedCorrectionSearch(rime::Prism& prism, const std::string& input, bool enabled)
      : prism_(prism), input_(input), enabled_(enabled) {}
  void expand(size_t begin, std::vector<rime::Prism::Match>* matches) {
    edits_.clear(); begin_ = begin;
    if (!enabled_) return;
    size_t size = 0;
    while (begin + size < input_.size() && size < 12 && letter(input_[begin + size])) ++size;
    if (size < 2) return;
    const auto raw = std::string_view(input_).substr(begin, std::min<size_t>(size, 7));
    std::set<Key> exact; bool whole_exact = false;
    const bool explicit_chunk = (begin && input_[begin - 1] == '\'') ||
      (begin + size < input_.size() && input_[begin + size] == '\'');
    for (const auto& m : *matches) {
      exact.insert({m.value, m.length});
      if (((begin == 0 && m.length == input_.size()) || (explicit_chunk && m.length == size)) && normal(m.value)) whole_exact = true;
    }
    // Do not change a legal standalone syllable, a single initial or a two-letter
    // fragment. Multi-syllable exact words still compete through dictionary scores.
    const bool shorthand = input_.find_first_of("aeiouv") == std::string::npos;
    if (!whole_exact && input_.size() >= 3 && !shorthand) walk(raw, 0, 0, 0, {});
    // Across an implicit boundary, pair two normal syllables under ONE edit token.
    // Explicit apostrophes/numbers terminate size above and are never crossed.
    if (!whole_exact && !shorthand) for (size_t boundary = 2; boundary <= 6 && boundary < size; ++boundary) {
      if (input_[begin + boundary - 1] == input_[begin + boundary]) continue;
      std::string swapped = input_.substr(begin, size);
      std::swap(swapped[boundary - 1], swapped[boundary]);
      int first; if (!prism_.GetValue(swapped.substr(0, boundary), &first) || !normal(first)) continue;
      std::vector<rime::Prism::Match> seconds;
      prism_.CommonPrefixSearch(std::string_view(swapped).substr(boundary, 6), &seconds);
      for (const auto& second : seconds) {
        if (second.length < 2 || !normal(second.value)) continue;
        CorrectionEdit e{'t', begin + boundary - 1, begin + boundary + 1,
                         swapped.substr(boundary - 1, 2), int(begin + boundary + 1),
                         -1.8 + .5 * CorrectionBoost('t', input_[begin + boundary - 1], input_[begin + boundary])};
        const Key key{first, boundary};
        if (!exact.count(key)) {
          edits_[key] = e;
          e.cross = -e.cross;
          carried_[begin + boundary].push_back({second, e});
        }
      }
    }
    if (auto carried = carried_.find(begin); carried != carried_.end()) {
      for (const auto& hit : carried->second) if (!exact.count({hit.match.value, hit.match.length}))
        edits_[{hit.match.value, hit.match.length}] = hit.edit;
      carried_.erase(carried);
    }
    for (auto it = edits_.begin(); it != edits_.end();) {
      if (exact.count(it->first)) it = edits_.erase(it);
      else { matches->push_back({it->first.first, it->first.second}); ++it; }
    }
  }
  const CorrectionEdit* edit(int value, size_t length) const {
    auto found = edits_.find({value, length}); return found == edits_.end() ? nullptr : &found->second;
  }
};

// None / one completed edit / paired swap pending at an implicit joint.
inline int AdvanceCorrection(int state, const rime::EdgeProperties& props) {
  CorrectionEdit edit;
  if (!props.is_correction) return state > 1 ? -1 : state;
  if (!ReadEdit(props.tips, &edit)) return -1;
  if (edit.cross > 0) return state == 0 ? edit.cross + 1 : -1;
  if (edit.cross < 0) return state == -edit.cross + 1 ? 1 : -1;
  return state == 0 ? 1 : -1;
}
inline bool HasTaggedCorrections(const rime::SyllableGraph& graph) {
  for (const auto& a : graph.edges) for (const auto& b : a.second) for (const auto& c : b.second)
    if (c.second.is_correction && c.second.tips.compare(0, 4, "me1:") == 0) return true;
  return false;
}
inline bool HasCompleteLiteralSpelling(const rime::SyllableGraph& graph) {
  if (!graph.input_length || graph.interpreted_length != graph.input_length) return false;
  std::vector<bool> reached(graph.input_length + 1); reached[0] = true;
  for (const auto& a : graph.edges) if (a.first < reached.size() && reached[a.first])
    for (const auto& b : a.second) if (b.first < reached.size())
      for (const auto& c : b.second)
        if (!c.second.is_correction && c.second.type == rime::kNormalSpelling) { reached[b.first] = true; break; }
  return reached.back();
}
// A repair is not evidence that a complete, equally compact literal spelling
// should disappear. Count only normal unedited edges in the existing lattice:
// xiao+xi+zhuang competes before xiao+xin+zhuang, while zi+a+jian is more
// fragmented than the genuine zai+jian transposition. No extra trie lookup.
inline size_t MinimumLiteralSyllables(const rime::SyllableGraph& graph) {
  const auto unreachable = std::numeric_limits<size_t>::max();
  if (!graph.input_length || graph.interpreted_length != graph.input_length) return unreachable;
  std::vector<size_t> count(graph.input_length + 1, unreachable); count[0] = 0;
  for (const auto& a : graph.edges) if (a.first < count.size() && count[a.first] != unreachable)
    for (const auto& b : a.second) if (b.first < count.size() && b.first > a.first)
      for (const auto& c : b.second)
        if (!c.second.is_correction && c.second.type == rime::kNormalSpelling) {
          count[b.first] = std::min(count[b.first], count[a.first] + 1); break;
        }
  return count.back();
}
inline bool HasLiteralSpellingWithAtMost(const rime::SyllableGraph& graph, size_t syllables) {
  return syllables && MinimumLiteralSyllables(graph) <= syllables;
}
inline void CopyUneditedGraph(const rime::SyllableGraph& original, rime::SyllableGraph* literal,
                              bool normal_only = false) {
  literal->input_length = original.input_length;
  literal->interpreted_length = original.interpreted_length;
  literal->vertices = original.vertices;
  for (const auto& a : original.edges) for (const auto& b : a.second) for (const auto& c : b.second)
    if (!c.second.is_correction && (!normal_only || c.second.type == rime::kNormalSpelling)) literal->edges[a.first][b.first].emplace(c);
  for (const auto& a : literal->edges) for (auto b = a.second.rbegin(); b != a.second.rend(); ++b)
    for (const auto& c : b->second) literal->indices[a.first][c.first].push_back(&c.second);
}
// Sentence composition is weaker evidence than an actual whole dictionary word.
// If the raw input has a complete literal spelling, retain its sentence lattice:
// don't let several independent repairs consume the poet's beam and then drop
// every full sentence at the one-edit validation boundary. No second trie search.
inline const rime::SyllableGraph& SentenceSpellingGraph(const rime::SyllableGraph& original,
                                                     rime::SyllableGraph* literal) {
  if (!HasTaggedCorrections(original) || !HasCompleteLiteralSpelling(original)) return original;
  CopyUneditedGraph(original, literal);
  return *literal;
}
inline std::vector<CorrectionEdit> SentenceRepairChoices(const rime::SyllableGraph& graph) {
  std::map<std::string, CorrectionEdit> unique;
  for (const auto& a : graph.edges) for (const auto& b : a.second) for (const auto& c : b.second) {
    CorrectionEdit edit;
    if (!ReadEdit(c.second.tips, &edit) || edit.cross < 0) continue;
    edit.credibility = c.second.credibility * (edit.cross > 0 ? 2 : 1);
    unique.emplace(EditTag(edit), edit);
  }
  std::vector<CorrectionEdit> result;
  for (const auto& item : unique) result.push_back(item.second);
  std::stable_sort(result.begin(), result.end(), [](const auto& a, const auto& b) { return a.credibility > b.credibility; });
  if (result.size() > 3) result.resize(3);
  return result;
}
inline void SingleRepairGraph(const rime::SyllableGraph& original, const CorrectionEdit& choice,
                              rime::SyllableGraph* selected) {
  selected->input_length = original.input_length;
  selected->interpreted_length = original.interpreted_length;
  selected->vertices = original.vertices;
  for (const auto& a : original.edges) for (const auto& b : a.second) for (const auto& c : b.second) {
    CorrectionEdit edit;
    const bool same = ReadEdit(c.second.tips, &edit) && edit.kind == choice.kind &&
      edit.start == choice.start && edit.end == choice.end && edit.replacement == choice.replacement;
    if (!c.second.is_correction || same) selected->edges[a.first][b.first].emplace(c);
  }
  for (const auto& a : selected->edges) for (auto b = a.second.rbegin(); b != a.second.rend(); ++b)
    for (const auto& c : b->second) selected->indices[a.first][c.first].push_back(&c.second);
}
/** Keep the best genuine shorthand AND the best edited spelling. A merely legal
 * syllable segmentation is not evidence that the intended dictionary word exists.
 */
inline void PruneBoundedCorrections(const std::string& input, const std::string& delimiters,
                                   rime::SyllableGraph* graph) {
  if (!HasTaggedCorrections(*graph)) { PreferMinimumAbbreviations(input, delimiters, graph); return; }
  if (graph->interpreted_length != input.size()) return;
  const size_t end = input.size(), inf = std::numeric_limits<size_t>::max() / 4;
  std::vector<int> states{0, 1};
  for (const auto& a : graph->edges) for (const auto& b : a.second) for (const auto& c : b.second) {
    CorrectionEdit e; if (ReadEdit(c.second.tips, &e) && e.cross > 0) states.push_back(e.cross + 1);
  }
  std::sort(states.begin(), states.end()); states.erase(std::unique(states.begin(), states.end()), states.end());
  auto state_index = [&](int value) -> size_t { return std::lower_bound(states.begin(), states.end(), value) - states.begin(); };
  auto cost = [&](size_t start, size_t finish, const rime::EdgeProperties& p) {
    if (p.type != rime::kAbbreviation) return size_t(0);
    size_t result = 0; for (auto i = start; i < finish; ++i) if (delimiters.find(input[i]) == delimiters.npos) result += 2;
    return result;
  };
  using Scores = std::vector<std::vector<size_t>>;
  Scores forward(end + 1, std::vector<size_t>(states.size(), inf)); forward[0][0] = 0;
  for (const auto& a : graph->edges) for (const auto& b : a.second) if (b.first <= end)
    for (const auto& c : b.second) if (c.second.type != rime::kCompletion)
      for (size_t s = 0; s < states.size(); ++s) if (forward[a.first][s] != inf) {
        int next = AdvanceCorrection(states[s], c.second); if (next < 0) continue;
        auto n = state_index(next); if (n < states.size() && states[n] == next)
          forward[b.first][n] = std::min(forward[b.first][n], forward[a.first][s] + cost(a.first, b.first, c.second));
      }
  std::set<std::tuple<size_t, size_t, int>> keep;
  for (size_t goal = 0; goal < 2; ++goal) {
    const auto best = forward[end][goal]; if (best == inf) continue;
    Scores backward(end + 1, std::vector<size_t>(states.size(), inf)); backward[end][goal] = 0;
    for (auto a = graph->edges.rbegin(); a != graph->edges.rend(); ++a) for (const auto& b : a->second) if (b.first <= end)
      for (const auto& c : b.second) if (c.second.type != rime::kCompletion)
        for (size_t s = 0; s < states.size(); ++s) {
          int next = AdvanceCorrection(states[s], c.second); if (next < 0) continue;
          auto n = state_index(next); if (n >= states.size() || states[n] != next || backward[b.first][n] == inf) continue;
          const auto weight = cost(a->first, b.first, c.second);
          backward[a->first][s] = std::min(backward[a->first][s], weight + backward[b.first][n]);
          if (forward[a->first][s] != inf && forward[a->first][s] + weight + backward[b.first][n] == best)
            keep.insert({a->first, b.first, c.first});
        }
  }
  if (keep.empty()) return;
  for (auto& a : graph->edges) for (auto& b : a.second) for (auto c = b.second.begin(); c != b.second.end();)
    if (c->second.type != rime::kCompletion && !keep.count({a.first, b.first, c->first})) c = b.second.erase(c); else ++c;
}

template<class Push, class Pop>
inline bool WalkCorrectionPathImpl(const rime::SyllableGraph& graph, const rime::Code& code,
                                  size_t end, size_t depth, size_t position, Push& push, Pop& pop,
                                  int state, bool edits, std::set<std::tuple<size_t,size_t,int>>& failed) {
  if (depth == code.size()) return position == end; // selected prefix may leave a paired carry
  if (failed.count({depth, position, state})) return false;
  auto a = graph.edges.find(position); if (a == graph.edges.end()) return false;
  for (auto b = a->second.rbegin(); b != a->second.rend(); ++b) {
    if (b->first > end) continue;
    auto c = b->second.find(code[depth]); if (c == b->second.end()) continue;
    if (!edits && c->second.is_correction) continue;
    int next = AdvanceCorrection(state, c->second); if (next < 0) continue;
    push(depth, position, b->first);
    if (WalkCorrectionPathImpl(graph, code, end, depth + 1, b->first, push, pop, next, edits, failed)) return true;
    pop(depth);
  }
  failed.insert({depth, position, state});
  return false;
}
template<class Push, class Pop>
inline bool WalkCorrectionPath(const rime::SyllableGraph& graph, const rime::Code& code,
                               size_t end, size_t depth, size_t position, Push push, Pop pop,
                               int state = 0) {
  std::set<std::tuple<size_t,size_t,int>> failed;
  // A candidate with an unchanged path is not a correction, even if an edited
  // segmentation happens to reach the same code. This is also the common fast path.
  if (!state && WalkCorrectionPathImpl(graph, code, end, depth, position, push, pop, 0, false, failed)) return true;
  failed.clear();
  return WalkCorrectionPathImpl(graph, code, end, depth, position, push, pop, state, true, failed);
}
inline bool ValidCorrectionPath(const rime::SyllableGraph& graph, const rime::Code& code, size_t end) {
  return WalkCorrectionPath(graph, code, end, 0, 0, [](auto, auto, auto) {}, [](auto) {});
}
inline bool HasNormalLiteralPath(const rime::SyllableGraph& graph, const rime::Code& code, size_t end) {
  std::set<size_t> positions{0};
  for (auto id : code) {
    std::set<size_t> next;
    for (auto position : positions) {
      auto a = graph.edges.find(position); if (a == graph.edges.end()) continue;
      for (const auto& b : a->second) if (b.first <= end) {
        auto c = b.second.find(id);
        if (c != b.second.end() && !c->second.is_correction && c->second.type == rime::kNormalSpelling) next.insert(b.first);
      }
    }
    positions = std::move(next); if (positions.empty()) return false;
  }
  return positions.count(end);
}
inline bool HasRepeatedFinalLetter(std::string_view raw) {
  return raw.size() >= 2 && raw.back() >= 'a' && raw.back() <= 'z' && raw.back() == raw[raw.size() - 2];
}
inline bool HasLiteralInitialContinuation(const rime::SyllableGraph& graph, const rime::Code& code,
                                         size_t* initial_start = nullptr) {
  if (code.empty() || !graph.input_length || graph.input_length != graph.interpreted_length) return false;
  for (const auto& a : graph.edges) {
    if (!a.first || a.first >= graph.input_length) continue;
    auto final = a.second.find(graph.input_length);
    if (final == a.second.end() || std::none_of(final->second.begin(), final->second.end(), [](const auto& spelling) {
          return !spelling.second.is_correction && spelling.second.type == rime::kAbbreviation;
        })) continue;
    // The same real entry must exactly cover the prefix. An arbitrary legal
    // initial inside a typo (sheng+k+qi) cannot establish a continuation.
    if (HasNormalLiteralPath(graph, code, a.first)) {
      if (initial_start) *initial_start = a.first;
      return true;
    }
  }
  return false;
}
inline bool IsBoundedCorrection(const rime::SyllableGraph& graph, const rime::Code& code, size_t end) {
  // A one-character repair must not replace a genuine multi-syllable phrase
  // merely by deleting a valid final syllable (shi+a -> shi).
  if (code.size() < 2 && HasCompleteLiteralSpelling(graph)) return false;
  std::vector<bool> path;
  return WalkCorrectionPath(graph, code, end, 0, 0,
    [&](auto depth, auto start, auto finish) { path.push_back(graph.edges.at(start).at(finish).at(code[depth]).is_correction); },
    [&](auto) { path.pop_back(); }) && std::find(path.begin(), path.end(), true) != path.end();
}
inline bool AdmissibleEntry(const rime::SyllableGraph& graph, const rime::DictEntry& entry, size_t end) {
  if (entry.matching_code_size && entry.matching_code_size < entry.code.size())
    return ValidCorrectionPath(graph, rime::Code(entry.code.begin(), entry.code.begin() + entry.matching_code_size), end);
  return ValidCorrectionPath(graph, entry.code, end);
}
// An internal envelope is stripped by JNI before any reading reaches the UI.
// It is candidate-specific, from the selected graph path, not inferred from text.
inline std::string CorrectionEnvelope(const rime::SyllableGraph& graph, const rime::Code& code,
                                      size_t end, size_t start) {
  if (!HasTaggedCorrections(graph)) return "";
  std::vector<const rime::EdgeProperties*> path;
  if (!WalkCorrectionPath(graph, code, end, 0, 0,
      [&](auto depth, auto a, auto b) { path.push_back(&graph.edges.at(a).at(b).at(code[depth])); },
      [&](auto) { path.pop_back(); })) return "";
  bool full = true; std::string result; std::set<std::tuple<char, size_t, size_t>> seen;
  for (const auto* p : path) {
    full = full && p->type == rime::kNormalSpelling;
    CorrectionEdit edit;
    if (!ReadEdit(p->tips, &edit) || !seen.insert({edit.kind, edit.start, edit.end}).second) continue;
    if (!result.empty()) result += ';';
    result += std::to_string(start + edit.start) + ',' + std::to_string(start + edit.end) + ',' + edit.kind + ',' + edit.replacement;
  }
  return result.empty() ? "" : std::string(full ? "1|" : "0|") + result;
}
inline std::string CandidateEnvelope(const rime::SyllableGraph& graph, const rime::Code& code,
                                     size_t end, size_t start) {
  // Consumption comes from the real candidate span, including delimiters. An
  // unchanged prefix is not a whole-input match merely because it has no edit.
  auto correction = CorrectionEnvelope(graph, code, end, start);
  return "2|" + std::to_string(start + end) + "|" + (correction.empty() ? "0|" : correction);
}
} // namespace modular_ime
#endif
