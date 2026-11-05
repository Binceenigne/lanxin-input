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
  set(poet_header_upstream "${source_root}/src/rime/gear/poet.h")
  file(SHA256 "${poet_header_upstream}" poet_header_sha)
  if(NOT poet_header_sha STREQUAL "e1d3453c21777b7b56ec7f6ecb918b90115e903d5991dffc249ae969c9d5bee5")
    message(FATAL_ERROR "Pinned Rime poet header SHA256 mismatch; refusing local patch")
  endif()
  file(READ "${poet_header_upstream}" poet_header)
  string(REPLACE "#include <rime/gear/contextual_translation.h>"
    "#include <rime/gear/contextual_translation.h>\n#include <rime/gear/grammar.h>" poet_header "${poet_header}")
  string(REPLACE "  template <class TranslatorT>"
    "  double EvaluateWholePhrase(const string& context, const DictEntry& entry) const {\n    return Grammar::Evaluate(context, entry.text, entry.weight, true, grammar_.get());\n  }\n\n  template <class TranslatorT>" poet_header "${poet_header}")
  set(poet_include "${CMAKE_CURRENT_BINARY_DIR}/patched-rime/include")
  file(MAKE_DIRECTORY "${poet_include}/rime/gear")
  file(CONFIGURE OUTPUT "${poet_include}/rime/gear/poet.h" CONTENT "${poet_header}" @ONLY)
  string(REPLACE "#include <rime/algo/syllabifier.h>"
    "#include <rime/algo/syllabifier.h>\n#include \"rime_bounded_correction.h\"" translator_patched "${translator_original}")
  string(REPLACE "  const SyllableGraph& syllable_graph() const { return syllable_graph_; }"
    "  const string& input() const { return input_; }\n  const SyllableGraph& syllable_graph() const { return syllable_graph_; }" translator_patched "${translator_patched}")
  # RimeResources emits grammar/language only for a verified installed model.
  # Without it, fixed edge penalties are not evidence for changing spelling.
  string(REPLACE "double sentence_cutoff_threshold)"
    "double sentence_cutoff_threshold, bool model_configured)" translator_patched "${translator_patched}")
  string(REPLACE "    set_exhausted(true);"
    "    model_configured_ = model_configured;\n    set_exhausted(true);" translator_patched "${translator_patched}")
  string(REPLACE "  bool enable_correction_;"
    "  bool enable_correction_;\n  bool model_configured_ = false;" translator_patched "${translator_patched}")
  string(REPLACE "  auto result = New<ScriptTranslation>("
    "  string grammar_language;\n  const bool model_configured = engine_->schema()->config()->GetString(\"grammar/language\", &grammar_language) && !grammar_language.empty();\n  auto result = New<ScriptTranslation>(" translator_patched "${translator_patched}")
  string(REPLACE "      this, corrector_.get(), poet_.get(), input, segment.start, end_of_input,\n      max_sentences_, sentence_cutoff_threshold_);"
    "      this, corrector_.get(), poet_.get(), input, segment.start, end_of_input,\n      max_sentences_, sentence_cutoff_threshold_, model_configured);" translator_patched "${translator_patched}")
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
  set(continuation_guard [=[  auto continues_literal = [&](const DictEntry& entry) {
    // An adjacent repeated tail remains eligible for the existing repeat repair.
    // A deliberately separated initial (xihuan'n) is a different source span.
    if (modular_ime::HasRepeatedFinalLetter(syllabifier_->input())) return false;
    if (!modular_ime::HasLiteralInitialContinuation(syllable_graph, entry.code, &continuation_start_)) return false;
    continuation_prefix_ = entry.text; continuation_code_ = entry.code; return true;
  };
  const bool literal_continuation =
      (user_phrase_ && user_phrase_iter_ != user_phrase_->rend() && !user_phrase_iter_->second.exhausted() &&
       user_phrase_iter_->second.Peek()->IsExactMatch() &&
       continues_literal(*user_phrase_iter_->second.Peek()));
  SyllableGraph continuation_graph;
  if (literal_continuation) {
    modular_ime::CopyUneditedGraph(syllable_graph, &continuation_graph);
    sentence_graph_override_ = &continuation_graph;
  }

]=])
  string(REPLACE "  bool has_reliable_phrase =" "${continuation_guard}  bool has_reliable_phrase =" translator_patched "${translator_patched}")
  string(REPLACE "      !is_correction_match(*phrase_iter_, consumed);"
    "      modular_ime::AdmissibleEntry(syllable_graph, *phrase_iter_->second.Peek(), consumed) &&\n      (!is_correction_match(*phrase_iter_, consumed) ||\n       (modular_ime::IsBoundedCorrection(syllable_graph, phrase_iter_->second.Peek()->code, consumed) &&\n        !literal_continuation &&\n        !modular_ime::HasLiteralSpellingWithAtMost(syllable_graph, phrase_iter_->second.Peek()->code.size())));" translator_patched "${translator_patched}")
  string(REPLACE "      !is_correction_match(*user_phrase_iter_, consumed);"
    "      modular_ime::AdmissibleEntry(syllable_graph, *user_phrase_iter_->second.Peek(), consumed) &&\n      (!is_correction_match(*user_phrase_iter_, consumed) ||\n       (modular_ime::IsBoundedCorrection(syllable_graph, user_phrase_iter_->second.Peek()->code, consumed) &&\n        !literal_continuation &&\n        !modular_ime::HasLiteralSpellingWithAtMost(syllable_graph, user_phrase_iter_->second.Peek()->code.size())));" translator_patched "${translator_patched}")
  set(sentence_quality_guard [=[  if (!sentences_.empty() && !literal_continuation && modular_ime::HasTaggedCorrections(syllable_graph)) {
    double repaired_score = -std::numeric_limits<double>::infinity();
    const auto preceding = translator_->GetPrecedingText(start_);
    auto compare_repair = [&](const auto& phrases, const auto& iter) {
      if (has_exact_match_phrase(phrases, iter, consumed) &&
          syllabifier_->IsCorrection(iter->second.Peek()->code, consumed) &&
          modular_ime::IsBoundedCorrection(syllable_graph, iter->second.Peek()->code, consumed))
        repaired_score = std::max(repaired_score, model_configured_ ?
          poet_->EvaluateWholePhrase(preceding, *iter->second.Peek()) : iter->second.Peek()->weight);
    };
    // Confirmed word heat is not evidence of a new spelling error. Use the
    // system correction prior for this literal-vs-repair comparison only.
    compare_repair(phrase_, phrase_iter_);
    if (std::isfinite(repaired_score)) {
      const auto compact = modular_ime::MinimumLiteralSyllables(syllable_graph);
      sentences_.erase(std::remove_if(sentences_.begin(), sentences_.end(), [&](const auto& sentence) {
        return sentence->matching_code().size() != compact ||
          !modular_ime::HasNormalLiteralPath(syllable_graph, sentence->matching_code(), sentence->end() - start_) ||
          (model_configured_ && sentence->weight() < repaired_score);
      }), sentences_.end());
    }
  }
  if (literal_continuation && !sentences_.empty() && !system_sentence_graph_.empty()) {
    auto shares_prefix = [&](const auto& sentence) {
      const auto code = sentence->matching_code();
      return sentence->text().compare(0, continuation_prefix_.size(), continuation_prefix_) == 0 &&
        code.size() >= continuation_code_.size() && std::equal(continuation_code_.begin(), continuation_code_.end(), code.begin());
    };
    auto system_sentence = poet_->MakeSentence(system_sentence_graph_, consumed, translator_->GetPrecedingText(start_));
    if (system_sentence && shares_prefix(sentences_.front()) && shares_prefix(system_sentence) &&
        modular_ime::ValidCorrectionPath(continuation_graph, system_sentence->matching_code(), consumed)) {
      // The same confirmed prefix benefits either segmentation. Its frequency
      // cannot select a different suffix merely by becoming one lexical edge.
      system_sentence->Offset(start_); system_sentence->set_syllabifier(syllabifier_);
      sentences_.erase(std::remove_if(sentences_.begin(), sentences_.end(), [&](const auto& sentence) {
        return sentence->text() == system_sentence->text();
      }), sentences_.end());
      sentences_.push_front(system_sentence);
    }
  }
  sentence_graph_override_ = nullptr;
  continuation_start_ = std::numeric_limits<size_t>::max();
  continuation_prefix_.clear(); continuation_code_.clear(); system_sentence_graph_.clear();
  return !CheckEmpty();]=])
  string(REPLACE "  return !CheckEmpty();" "${sentence_quality_guard}" translator_patched "${translator_patched}")
  string(REPLACE "  candidate_->set_syllabifier(syllabifier_);"
    "  auto visible = candidate_->comment();\n  auto marker = visible.find(char(30)); if (marker != string::npos) visible.resize(marker);\n  auto edits = modular_ime::CandidateEnvelope(syllabifier_->syllable_graph(), candidate_->matching_code(), candidate_->end() - start_, start_);\n  candidate_->set_comment(visible + string(1, char(30)) + edits);\n  candidate_->set_syllabifier(syllabifier_);" translator_patched "${translator_patched}")
  string(REPLACE "    candidate_ = sentences_[0];\n    return true;"
    "    candidate_ = sentences_[0];\n    if (!modular_ime::ValidCorrectionPath(syllabifier_->syllable_graph(), candidate_->matching_code(), candidate_->end() - start_)) { sentences_.pop_front(); goto iter_incremented; }\n    return true;" translator_patched "${translator_patched}")
  string(REPLACE "    const auto& entry = uter.Peek();"
    "    const auto& entry = uter.Peek();\n    if (!modular_ime::AdmissibleEntry(syllabifier_->syllable_graph(), *entry, user_phrase_code_length)) { if (!uter.Next()) ++user_phrase_iter_; goto iter_incremented; }" translator_patched "${translator_patched}")
  string(REPLACE "    const auto& entry = iter.Peek();"
    "    const auto& entry = iter.Peek();\n    if (!modular_ime::AdmissibleEntry(syllabifier_->syllable_graph(), *entry, phrase_code_length)) { if (!iter.Next()) ++phrase_iter_; goto iter_incremented; }" translator_patched "${translator_patched}")
  string(REPLACE "            if (user_is_correction) {"
    "            if (user_is_correction) {\n              if (iter.Peek()->IsExactMatch() && !syllabifier_->IsCorrection(iter.Peek()->code, phrase_code_length)) return false;" translator_patched "${translator_patched}")
  set(literal_word_guard [=[  // Preserve real full normal-spelling words, not arbitrary literal
  // sentences. The older one-character guard also protects genuine shorthand.
  if (phrase_ && !phrase_->empty()) {
    auto& longest = *phrase_->rbegin();
    if (longest.first == consumed && !longest.second.exhausted() &&
        syllabifier_->IsCorrection(longest.second.Peek()->code, consumed)) {
      const auto compact = modular_ime::MinimumLiteralSyllables(syllable_graph);
      const bool normal = compact != std::numeric_limits<size_t>::max();
      if (longest.second.Peek()->code.size() == 1 || normal) {
        SyllableGraph literal; modular_ime::CopyUneditedGraph(syllable_graph, &literal, normal);
        auto exact_entry = [&](const auto& entries) -> an<DictEntry> {
          if (!entries || entries->empty() || entries->rbegin()->first != consumed) return nullptr;
          auto& iter = entries->rbegin()->second;
          for (size_t tried = 0; tried < 64 && !iter.exhausted(); ++tried) {
            auto entry = iter.Peek();
            if (entry->IsExactMatch() && (!normal || entry->code.size() == compact)) return entry;
            if (!iter.Next()) break;
          }
          return nullptr;
        };
        auto entry = exact_entry(dict->Lookup(literal, 0, &translator_->blacklist(), predict_word));
        if (user_dict) {
          auto personal = exact_entry(user_dict->Lookup(literal, 0, 0, predict_word ? 4 : 0));
          if (personal) entry = personal;
        }
        if (entry) {
          literal_preference_ = New<Phrase>(translator_->language(), "phrase", start_, start_ + consumed, entry);
          literal_preference_->set_quality(std::exp(entry->weight) + translator_->initial_quality() +
                                          entry->quality_len / (end_of_input_ - start_));
        }
      }
    }
  }
]=])
  string(REPLACE "  if (!phrase_ && !user_phrase_)"
    "${literal_word_guard}  if (!phrase_ && !user_phrase_)" translator_patched "${translator_patched}")
  string(REPLACE "  const int kMaxSyllablesForUserPhraseQuery = 5;\n  const auto& syllable_graph = syllabifier_->syllable_graph();"
    "  const int kMaxSyllablesForUserPhraseQuery = 5;\n  SyllableGraph literal_graph;\n  const auto& syllable_graph = sentence_graph_override_ ? *sentence_graph_override_ : modular_ime::SentenceSpellingGraph(syllabifier_->syllable_graph(), &literal_graph);" translator_patched "${translator_patched}")
  string(REPLACE "  an<Phrase> candidate_ = nullptr;"
    "  const SyllableGraph* sentence_graph_override_ = nullptr;\n  size_t continuation_start_ = std::numeric_limits<size_t>::max();\n  string continuation_prefix_;\n  Code continuation_code_;\n  WordGraph system_sentence_graph_;\n  an<Phrase> literal_preference_;\n  an<Phrase> candidate_ = nullptr;" translator_patched "${translator_patched}")
  set(old_system_enroll [=[    EnrollEntries(same_start_pos, dict->Lookup(syllable_graph, x.first,
                                               &translator_->blacklist()));]=])
  set(new_system_enroll [=[    auto entries = dict->Lookup(syllable_graph, x.first, &translator_->blacklist());
    if (continuation_start_ != std::numeric_limits<size_t>::max()) {
      auto& neutral = system_sentence_graph_[x.first];
      neutral = same_start_pos;
      if (x.first == 0) {
        auto prefix = neutral.find(int(continuation_start_));
        if (prefix != neutral.end()) prefix->second.erase(std::remove_if(prefix->second.begin(), prefix->second.end(), [&](const auto& entry) {
          return entry->text == continuation_prefix_ && entry->code == continuation_code_;
        }), prefix->second.end());
      }
      // Retain all other real user entries, including learned suffixes. Only
      // the proven shared-prefix lexical edge differs between the two graphs.
      map<int, DictEntryList> system;
      EnrollEntries(system, entries);
      auto merge_system = [&](auto& target) {
        for (const auto& end : system) {
          auto& combined = target[end.first];
          for (const auto& entry : end.second) {
            if (combined.size() >= translator_->max_homophones()) break;
            combined.push_back(entry);
          }
        }
      };
      merge_system(same_start_pos); merge_system(neutral);
    } else EnrollEntries(same_start_pos, entries);]=])
  string(FIND "${translator_patched}" "${old_system_enroll}" system_enroll_anchor)
  if(system_enroll_anchor LESS 0)
    message(FATAL_ERROR "Pinned Rime system word graph anchor unavailable")
  endif()
  string(REPLACE "${old_system_enroll}" "${new_system_enroll}" translator_patched "${translator_patched}")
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
  string(REPLACE "#include \"rime_bounded_correction.h\""
    "#include \"rime_bounded_correction.h\"\n#include \"rime_candidate_organization.h\"" translator_patched "${translator_patched}")
  set(organization_method [=[  an<Translation> Organized(const an<ScriptTranslation>& self, Dictionary* dict, UserDictionary* personal) {
    const auto& graph = syllabifier_->syllable_graph();
    auto first = Peek();
    an<Translation> literal;
    // Intentional initials/mixed spelling retain the original rich whole-word
    // competition. Only an actual repair opts an otherwise incomplete path in.
    if (first && modular_ime::HasTaggedCorrections(graph) &&
        (modular_ime::HasCompleteLiteralSpelling(graph) || !modular_ime::CandidateEdit(first).empty())) {
      SyllableGraph unedited; modular_ime::CopyUneditedGraph(graph, &unedited, true);
      auto words = dict->Lookup(unedited, 0, &translator_->blacklist(), false);
      auto own = personal ? personal->Lookup(unedited, 0, 0, 0) : nullptr;
      literal = New<modular_ime::LiteralCandidateLane>(words, own,
        [self](an<DictEntry> entry, size_t end, bool personal) -> an<Candidate> {
          auto result = New<Phrase>(self->translator_->language(), personal ? "user_phrase" : "phrase", self->start_, self->start_ + end, entry);
          result->set_quality(std::exp(entry->weight) + self->translator_->initial_quality() +
                              entry->quality_len / (self->end_of_input_ - self->start_));
          result->set_preedit(self->syllabifier_->GetPreeditString(*result));
          auto comment = result->comment();
          if (comment.empty()) {
            auto spelling = self->syllabifier_->GetOriginalSpelling(*result);
            if (self->translator_->always_show_comments() || spelling != result->preedit()) comment = spelling;
          }
          auto marker = comment.find(char(30));
          if (marker != string::npos) comment.resize(marker);
          result->set_comment(comment + string(1, char(30)) + modular_ime::CandidateEnvelope(self->syllabifier_->syllable_graph(), result->matching_code(), end, self->start_));
          result->set_syllabifier(self->syllabifier_); return result;
        });
    }
    return New<modular_ime::OrganizedCandidateTranslation>(self, literal, end_of_input_);
  }

]=])
  string(REPLACE "  bool Evaluate(Dictionary* dict, UserDictionary* user_dict);"
    "  bool Evaluate(Dictionary* dict, UserDictionary* user_dict);\n${organization_method}" translator_patched "${translator_patched}")
  string(REPLACE "  auto deduped = New<DistinctTranslation>(result);"
    "  auto deduped = result->Organized(result, dict_.get(), enable_user_dict ? user_dict_.get() : nullptr);" translator_patched "${translator_patched}")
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
  target_include_directories(${target} BEFORE PRIVATE "${poet_include}" "${CMAKE_CURRENT_FUNCTION_LIST_DIR}/..")
  set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${upstream}" "${translator_upstream}" "${poet_header_upstream}")
endfunction()
