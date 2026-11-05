// SPDX-License-Identifier: GPL-3.0-or-later
#ifndef MODULAR_IME_CANDIDATE_ORGANIZATION_H_
#define MODULAR_IME_CANDIDATE_ORGANIZATION_H_
#include <rime/translation.h>
#include <rime/dict/dictionary.h>
#include <rime/dict/user_dictionary.h>
#include <rime/gear/translator_commons.h>
#include <deque>
#include <algorithm>
#include <cmath>
#include <limits>
#include <functional>
#include <set>
#include <tuple>

namespace modular_ime {
// A lazy, real-dictionary prefix lane. No second decoder/session, spelling variants,
// fabricated words or rewritten candidate spans. Surplus homophones remain in the
// original translation and are still available during continued paging.
class LiteralCandidateLane : public rime::Translation {
 public:
  using Factory=std::function<rime::an<rime::Candidate>(rime::an<rime::DictEntry>,size_t,bool)>;
  LiteralCandidateLane(rime::an<rime::DictEntryCollector> system,
                       rime::an<rime::UserDictEntryCollector> personal,Factory factory)
      : system_(system),personal_(personal),factory_(std::move(factory)) {
    if(system_)si_=system_->rbegin();if(personal_)pi_=personal_->rbegin();
  }
  bool Next() override { if(!Peek())return false;Advance();current_.reset();return bool(Peek()); }
  rime::an<rime::Candidate> Peek() override {
    if(current_)return current_;
    while(true){
      auto se=system_&&si_!=system_->rend()?si_->first:0;
      auto pe=personal_&&pi_!=personal_->rend()?pi_->first:0;
      const auto end=std::max(se,pe);
      if(!end){set_exhausted(true);return nullptr;}
      if(end!=end_){end_=end;count_=0;best_=-std::numeric_limits<double>::infinity();}
      auto sys=se==end&&!si_->second.exhausted()?si_->second.Peek():nullptr;
      auto own=pe==end&&!pi_->second.exhausted()?pi_->second.Peek():nullptr;
      if(!sys&&!own){SkipGroup();continue;}
      own_=own!=nullptr;const auto entry=own_?own:sys;
      best_=std::max(best_,entry->weight);
      // Give the first real syllable enough characters for uncommon names/coining.
      // Phrase groups remain compact; lower-probability homophones stay pageable.
      const bool character = entry->code.size()==1 && entry->IsExactMatch();
      const size_t cap=character?24:8;
      if(count_>=cap||(!character&&count_>=2&&entry->weight<best_-std::log(100.0))){SkipGroup();continue;}
      current_=factory_(entry,end_,own_);return current_;
    }
  }
 private:
  void Advance(){
    if(own_){if(!pi_->second.Next())++pi_;}
    else if(!si_->second.Next())++si_;
    ++count_;
  }
  void SkipGroup(){
    if(system_&&si_!=system_->rend()&&si_->first==end_)++si_;
    if(personal_&&pi_!=personal_->rend()&&pi_->first==end_)++pi_;
  }
  rime::an<rime::DictEntryCollector> system_;
  rime::an<rime::UserDictEntryCollector> personal_;
  rime::DictEntryCollector::reverse_iterator si_;
  rime::UserDictEntryCollector::reverse_iterator pi_;
  Factory factory_;
  size_t end_=0,count_=0;bool own_=false;
  double best_=-std::numeric_limits<double>::infinity();
  rime::an<rime::Candidate> current_;
};

inline std::string CandidateEdit(const rime::an<rime::Candidate>& candidate){
  auto comment=candidate->comment();auto at=comment.find(char(30));
  if(at==std::string::npos)return {};
  auto value=comment.substr(at+1);
  if(value.compare(0,2,"2|")==0){auto end=value.find('|',2);if(end==std::string::npos)return {};value.erase(0,end+1);}
  auto end=value.find('|');return end==std::string::npos?std::string():value.substr(end+1);
}

class OrganizedCandidateTranslation : public rime::Translation {
 public:
  OrganizedCandidateTranslation(rime::an<rime::Translation> source,
                                 rime::an<rime::Translation> literal,size_t full_end)
      : source_(source),literal_(literal),full_end_(full_end),phase_(literal?0:4) {}
  bool Next() override {if(!Peek())return false;current_.reset();return bool(Peek());}
  rime::an<rime::Candidate> Peek() override {
    if(current_)return current_;
    while(true){
      rime::an<rime::Candidate> candidate;
      if(phase_==0){
        candidate=TakeSource();
        if(candidate){primary_=rime::As<rime::Phrase>(candidate);primary_repaired_=!CandidateEdit(candidate).empty();}
        phase_=1;
      }else if(phase_==1){
        auto next=literal_->Peek();
        if(next&&next->end()==full_end_){candidate=next;literal_->Next();}
        else {phase_=2;continue;}
      }else if(phase_==2){
        // Bounded examination of the original whole-input head. Keep homophones
        // of a real repair, or a missing final letter (niha -> nihao), without
        // flooding a valid spelling with unrelated edited phrases.
        while(probed_<8){
          auto next=SourcePeek();if(!next||next->end()<full_end_)break;
          auto value=TakeSource();++probed_;
          auto phrase=rime::As<rime::Phrase>(value);auto edit=CandidateEdit(value);
          const auto tail=std::to_string(full_end_)+","+std::to_string(full_end_)+",i,";
          const bool same=primary_repaired_&&primary_&&phrase&&phrase->matching_code()==primary_->matching_code();
          const bool completion=!primary_repaired_&&edit.compare(0,tail.size(),tail)==0&&edit.size()==tail.size()+1;
          if(!edit.empty()&&((same&&repairs_<3)||(completion&&repairs_<1))){candidate=value;++repairs_;break;}
          deferred_.push_back(value);
        }
        if(!candidate){phase_=3;continue;}
      }else if(phase_==3){
        candidate=literal_->Peek();if(candidate)literal_->Next();else {phase_=4;continue;}
      }else{
        if(!deferred_.empty()){candidate=deferred_.front();deferred_.pop_front();}
        else candidate=TakeSource();
      }
      if(!candidate){set_exhausted(true);return nullptr;}
      // Same text may consume different input or carry a cross-syllable edit.
      // Keeping that identity is essential for real selection and suffix learning.
      auto key=std::make_tuple(candidate->text(),candidate->end(),CandidateEdit(candidate));
      if(!seen_.insert(std::move(key)).second)continue;
      current_=candidate;return current_;
    }
  }
 private:
  rime::an<rime::Candidate> TakeSource(){
    auto value=SourcePeek();if(value)advance_source_=true;return value;
  }
  rime::an<rime::Candidate> SourcePeek(){
    // Do not prepare one extra potentially expensive corrected sentence on every
    // Peek. Advancing belongs to the next request, as in Rime's cache translation.
    if(advance_source_){source_->Next();advance_source_=false;}
    if(source_->exhausted())return nullptr;
    return source_->Peek();
  }
  rime::an<rime::Translation> source_,literal_;
  size_t full_end_,probed_=0,repairs_=0;int phase_;
  bool primary_repaired_=false,advance_source_=false;
  rime::an<rime::Phrase> primary_;
  rime::an<rime::Candidate> current_;
  std::deque<rime::an<rime::Candidate>> deferred_;
  std::set<std::tuple<std::string,size_t,std::string>> seen_;
};
} // namespace modular_ime
#endif
