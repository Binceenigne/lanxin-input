# The cached upstream checkout stays untouched. Refuse to patch another source revision,
# then compile generated translation units with Rime's original target configuration.
function(modular_patch_rime_syllabifier target source_root)
  set(upstream "${source_root}/src/rime/algo/syllabifier.cc")
  set(expected_sha "4f138ada579bc82b1e9193c2892e12e084656cff615ae2cd14916b0c3b4531d3")
  file(SHA256 "${upstream}" actual_sha)
  if(NOT actual_sha STREQUAL expected_sha)
    message(FATAL_ERROR "Pinned Rime syllabifier SHA256 mismatch; refusing local patch")
  endif()
  file(READ "${upstream}" original)
  string(REPLACE "#include \"syllabifier.h\"" "#include \"rime_bounded_correction.h\"" patched "${original}")
  string(REPLACE "  size_t farthest = 0;"
    "  modular_ime::BoundedCorrectionSearch correction_search(prism, input, corrector_ != nullptr);\n  size_t farthest = 0;" patched "${patched}")
  set(old_search [=[    if (corrector_) {
      for (auto& m : matches) {
        exact_match_syllables.insert(m.value);
      }
      Corrections corrections;
      corrector_->ToleranceSearch(prism, string{current_input}, &corrections,
                                  5);
      for (const auto& m : corrections) {
        for (auto accessor = prism.QuerySpelling(m.first);
             !accessor.exhausted(); accessor.Next()) {
          auto props = accessor.properties();
          if (props.type == kNormalSpelling && !props.is_correction) {
            matches.push_back({m.first, m.second.length});
            break;
          }
        }
      }
    }]=])
  string(FIND "${patched}" "${old_search}" anchor)
  if(anchor LESS 0)
    message(FATAL_ERROR "Pinned Rime correction search anchor unavailable")
  endif()
  string(REPLACE "${old_search}" "    correction_search.expand(begin_pos, &matches);" patched "${patched}")
  set(old_properties [=[            if (corrector_ && exact_match_syllables.find(m.value) ==
                                  exact_match_syllables.end()) {
              props.is_correction = true;
              props.credibility = kCorrectionCredibility;
            }]=])
  set(new_properties [=[            if (const auto* edit = correction_search.edit(m.value, m.length)) {
              if (props.type != kNormalSpelling || props.is_correction) { accessor.Next(); continue; }
              props.is_correction = true;
              props.credibility = edit->credibility;
              props.tips = modular_ime::EditTag(*edit);
            }]=])
  string(FIND "${patched}" "${old_properties}" anchor)
  if(anchor LESS 0)
    message(FATAL_ERROR "Pinned Rime correction properties anchor unavailable")
  endif()
  string(REPLACE "${old_properties}" "${new_properties}" patched "${patched}")
  string(REPLACE "              it->second.type = (std::min)(it->second.type, props.type);"
    "              if ((!props.is_correction && it->second.is_correction) || props.credibility > it->second.credibility) it->second = props;\n              else it->second.type = (std::min)(it->second.type, props.type);" patched "${patched}")
  # Correction alternatives must not create false overlap penalties on the
  # original syllables. Only literal Y+X paths can make a literal Z ambiguous.
  string(REPLACE "    size_t joint = y.first;"
    "    if (std::none_of(y.second.begin(), y.second.end(), [](const auto& p) { return !p.second.is_correction && p.second.type < kAbbreviation; })) continue;\n    size_t joint = y.first;" patched "${patched}")
  string(REPLACE "      if (x.first == end) {"
    "      if (x.first == end && std::any_of(x.second.begin(), x.second.end(), [](const auto& p) { return !p.second.is_correction && p.second.type < kAbbreviation; })) {" patched "${patched}")
  string(REPLACE "          spelling.second.ambiguous_source_positions.insert(start);"
    "          if (!spelling.second.is_correction) spelling.second.ambiguous_source_positions.insert(start);" patched "${patched}")
  string(REPLACE "  Transpose(graph);"
    "  modular_ime::PruneBoundedCorrections(input, delimiters_, graph);\n  Transpose(graph);" patched "${patched}")
  if(patched STREQUAL original)
    message(FATAL_ERROR "Rime syllabifier patch anchors unavailable")
  endif()
  set(generated "${CMAKE_CURRENT_BINARY_DIR}/patched-rime/syllabifier.cc")
  file(MAKE_DIRECTORY "${CMAKE_CURRENT_BINARY_DIR}/patched-rime")
  file(CONFIGURE OUTPUT "${generated}" CONTENT "${patched}" @ONLY)
  set(translator_upstream "${source_root}/src/rime/gear/script_translator.cc")
  file(SHA256 "${translator_upstream}" translator_sha)
  if(NOT translator_sha STREQUAL "539f28a31fa3f238d84088914597df1ac429906d9d5b4fd237151220f0b68848")
    message(FATAL_ERROR "Pinned Rime script translator SHA256 mismatch; refusing local patch")
  endif()
  file(READ "${translator_upstream}" translator_original)
  string(REPLACE "#include <rime/algo/syllabifier.h>"
    "#include <rime/algo/syllabifier.h>\n#include \"rime_bounded_correction.h\"" translator_patched "${translator_original}")
  # Use the same edit-state constraints for dictionary candidates, preedit, spans
  # and correction metadata. A cross-joint swap is a paired, single edit.
  string(FIND "${translator_patched}" "  if (depth == task->code.size()) {" dfs_start)
  string(FIND "${translator_patched}" "\n}  // anonymous namespace" dfs_end)
  if(dfs_start LESS 0 OR dfs_end LESS dfs_start)
    message(FATAL_ERROR "Pinned Rime path traversal anchor unavailable")
  endif()
  string(SUBSTRING "${translator_patched}" 0 ${dfs_start} dfs_prefix)
  string(SUBSTRING "${translator_patched}" ${dfs_end} -1 dfs_suffix)
  set(translator_patched "${dfs_prefix}  return modular_ime::WalkCorrectionPath(task->graph, task->code, task->target_pos, depth, current_pos,\n    [task](size_t d, size_t a, size_t b) { task->push(task, d, a, b); },\n    [task](size_t d) { task->pop(task, d); });\n}\n${dfs_suffix}")
  string(REPLACE "      !is_correction_match(*phrase_iter_, consumed);"
    "      modular_ime::AdmissibleEntry(syllable_graph, *phrase_iter_->second.Peek(), consumed) &&\n      (!is_correction_match(*phrase_iter_, consumed) ||\n       modular_ime::IsBoundedCorrection(syllable_graph, phrase_iter_->second.Peek()->code, consumed));" translator_patched "${translator_patched}")
  string(REPLACE "      !is_correction_match(*user_phrase_iter_, consumed);"
    "      modular_ime::AdmissibleEntry(syllable_graph, *user_phrase_iter_->second.Peek(), consumed) &&\n      (!is_correction_match(*user_phrase_iter_, consumed) ||\n       modular_ime::IsBoundedCorrection(syllable_graph, user_phrase_iter_->second.Peek()->code, consumed));" translator_patched "${translator_patched}")
  string(REPLACE "  candidate_->set_syllabifier(syllabifier_);"
    "  auto visible = candidate_->comment();\n  auto marker = visible.find(char(30)); if (marker != string::npos) visible.resize(marker);\n  auto edits = modular_ime::CorrectionEnvelope(syllabifier_->syllable_graph(), candidate_->matching_code(), candidate_->end() - start_, start_);\n  candidate_->set_comment(visible + (edits.empty() ? string() : string(1, char(30)) + edits));\n  candidate_->set_syllabifier(syllabifier_);" translator_patched "${translator_patched}")
  string(REPLACE "    candidate_ = sentences_[0];\n    return true;"
    "    candidate_ = sentences_[0];\n    if (!modular_ime::ValidCorrectionPath(syllabifier_->syllable_graph(), candidate_->matching_code(), candidate_->end() - start_)) { sentences_.pop_front(); goto iter_incremented; }\n    return true;" translator_patched "${translator_patched}")
  string(REPLACE "    const auto& entry = uter.Peek();"
    "    const auto& entry = uter.Peek();\n    if (!modular_ime::AdmissibleEntry(syllabifier_->syllable_graph(), *entry, user_phrase_code_length)) { if (!uter.Next()) ++user_phrase_iter_; goto iter_incremented; }" translator_patched "${translator_patched}")
  string(REPLACE "    const auto& entry = iter.Peek();"
    "    const auto& entry = iter.Peek();\n    if (!modular_ime::AdmissibleEntry(syllabifier_->syllable_graph(), *entry, phrase_code_length)) { if (!iter.Next()) ++phrase_iter_; goto iter_incremented; }" translator_patched "${translator_patched}")
  string(REPLACE "            if (user_is_correction) {"
    "            if (user_is_correction) {\n              if (iter.Peek()->IsExactMatch() && !syllabifier_->IsCorrection(iter.Peek()->code, phrase_code_length)) return false;" translator_patched "${translator_patched}")
  set(literal_word_guard [=[  // Protect an actual whole literal word, including a genuine initial
  // abbreviation, from a one-character repair that just discards its final
  // initial (shengq -> sheng). A mere possible abbreviation segmentation is
  // insufficient: shneg/shng/shengg must still recover the real single syllable.
  if (phrase_ && !phrase_->empty()) {
    auto& longest = *phrase_->rbegin();
    if (longest.first == consumed && !longest.second.exhausted() &&
        longest.second.Peek()->code.size() == 1 &&
        syllabifier_->IsCorrection(longest.second.Peek()->code, consumed)) {
      SyllableGraph literal; modular_ime::CopyUneditedGraph(syllable_graph, &literal);
      auto unedited = dict->Lookup(literal, 0, &translator_->blacklist(), predict_word);
      if (unedited && !unedited->empty() && unedited->rbegin()->first == consumed &&
          !unedited->rbegin()->second.exhausted() && unedited->rbegin()->second.Peek()->IsExactMatch()) {
        auto entry = unedited->rbegin()->second.Peek();
        if (user_dict) {
          auto personal = user_dict->Lookup(literal, 0, 0, predict_word ? 4 : 0);
          if (personal && !personal->empty() && personal->rbegin()->first == consumed &&
              !personal->rbegin()->second.exhausted() && personal->rbegin()->second.Peek()->IsExactMatch())
            entry = personal->rbegin()->second.Peek();
        }
        literal_preference_ = New<Phrase>(translator_->language(), "phrase", start_, start_ + consumed, entry);
        literal_preference_->set_quality(std::exp(entry->weight) + translator_->initial_quality() +
                                        entry->quality_len / (end_of_input_ - start_));
      }
    }
  }
]=])
  string(REPLACE "  if (!phrase_ && !user_phrase_)"
    "${literal_word_guard}  if (!phrase_ && !user_phrase_)" translator_patched "${translator_patched}")
  string(REPLACE "  const int kMaxSyllablesForUserPhraseQuery = 5;\n  const auto& syllable_graph = syllabifier_->syllable_graph();"
    "  const int kMaxSyllablesForUserPhraseQuery = 5;\n  SyllableGraph literal_graph;\n  const auto& syllable_graph = sentence_graph_override_ ? *sentence_graph_override_ : modular_ime::SentenceSpellingGraph(syllabifier_->syllable_graph(), &literal_graph);" translator_patched "${translator_patched}")
  string(REPLACE "  an<Phrase> candidate_ = nullptr;"
    "  const SyllableGraph* sentence_graph_override_ = nullptr;\n  an<Phrase> literal_preference_;\n  an<Phrase> candidate_ = nullptr;" translator_patched "${translator_patched}")
  string(REPLACE "    kSentence," "    kLiteral,\n    kSentence," translator_patched "${translator_patched}")
  string(REPLACE "      case kSentence:" "      case kLiteral: literal_preference_.reset(); break;\n      case kSentence:" translator_patched "${translator_patched}")
  string(REPLACE "  if (!sentences_.empty()) {\n    candidate_source_"
    "  if (literal_preference_ && candidate_index_ == 0) { candidate_source_ = kLiteral; candidate_ = literal_preference_; return true; }\n  if (!sentences_.empty()) {\n    candidate_source_" translator_patched "${translator_patched}")
  # The upstream four-correction display cap hides all corrected prefix choices
  # after four homophones. Keep lazy menu iteration and the existing 8/64-entry
  # JNI request bounds; semantic edit budgets already constrain every candidate.
  set(correction_cap [=[  } while (enable_correction_ &&
           syllabifier_->IsCorrection(candidate_->code(),
                                      candidate_->end() - start_) &&
           // limit the number of correction candidates
           ++correction_count_ > max_corrections_);]=])
  string(FIND "${translator_patched}" "${correction_cap}" cap_anchor)
  if(cap_anchor LESS 0)
    message(FATAL_ERROR "Pinned Rime correction display cap anchor unavailable")
  endif()
  string(REPLACE "${correction_cap}" "  } while (false);" translator_patched "${translator_patched}")
  string(REPLACE "  const size_t max_corrections_ = 4;\n  size_t correction_count_ = 0;\n" "" translator_patched "${translator_patched}")
  string(REPLACE "    sentence->Offset(start_);\n    sentence->set_syllabifier(syllabifier_);\n    return sentence;"
    "    if (!modular_ime::ValidCorrectionPath(syllable_graph, sentence->matching_code(), sentence->end())) sentence.reset();\n    if (sentence) { sentence->Offset(start_); sentence->set_syllabifier(syllabifier_); return sentence; }" translator_patched "${translator_patched}")
  set(sentence_fallback [=[  if (!sentence_graph_override_ && modular_ime::HasTaggedCorrections(syllable_graph) &&
      !modular_ime::HasCompleteLiteralSpelling(syllable_graph)) {
    // Only when the broad poet beam produced no valid complete sentence. Retry
    // at most three single-edit lattices; never enumerate spelling variants or
    // repeat this work on an already valid literal composition.
    for (const auto& edit : modular_ime::SentenceRepairChoices(syllable_graph)) {
      SyllableGraph repair; modular_ime::SingleRepairGraph(syllable_graph, edit, &repair);
      sentence_graph_override_ = &repair;
      auto sentence = MakeSentence(dict, user_dict);
      sentence_graph_override_ = nullptr;
      if (sentence) return sentence;
    }
  }
]=])
  string(REPLACE "  return nullptr;\n}\n\n}  // namespace rime"
    "${sentence_fallback}  return nullptr;\n}\n\n}  // namespace rime" translator_patched "${translator_patched}")
  set(translator_generated "${CMAKE_CURRENT_BINARY_DIR}/patched-rime/script_translator.cc")
  file(CONFIGURE OUTPUT "${translator_generated}" CONTENT "${translator_patched}" @ONLY)
  get_target_property(original_sources ${target} SOURCES)
  set(replaced_count 0)
  set(translator_replaced_count 0)
  set(patched_sources "")
  foreach(source IN LISTS original_sources)
    if(source MATCHES "(^|[/\\\\])rime[/\\\\]algo[/\\\\]syllabifier\\.cc$")
      list(APPEND patched_sources "${generated}")
      math(EXPR replaced_count "${replaced_count} + 1")
    elseif(source MATCHES "(^|[/\\\\])rime[/\\\\]gear[/\\\\]script_translator\\.cc$")
      list(APPEND patched_sources "${translator_generated}")
      math(EXPR translator_replaced_count "${translator_replaced_count} + 1")
    else()
      list(APPEND patched_sources "${source}")
    endif()
  endforeach()
  if(NOT replaced_count EQUAL 1 OR NOT translator_replaced_count EQUAL 1)
    message(FATAL_ERROR "Expected exactly one Rime syllabifier and script translator source")
  endif()
  set_property(TARGET ${target} PROPERTY SOURCES "${patched_sources}")
  target_include_directories(${target} PRIVATE "${CMAKE_CURRENT_FUNCTION_LIST_DIR}/..")
  set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${upstream}" "${translator_upstream}")
endfunction()
