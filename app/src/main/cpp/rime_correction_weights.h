#ifndef MODULAR_IME_RIME_CORRECTION_WEIGHTS_H_
#define MODULAR_IME_RIME_CORRECTION_WEIGHTS_H_
#include <array>
#include <bitset>
#include <cmath>
#include <cstdlib>
#include <stdexcept>
#include <string>
#include <string_view>
namespace modular_ime {
// Three-character aggregate classes have a fixed finite key space. Lookup on the
// decoder hot path needs no tree walk, string construction, allocation or hashing.
class CorrectionWeights {
  std::array<double,4*26*26> values_{};
  std::bitset<4*26*26> present_;
  size_t size_=0;
  static size_t index(char kind,char first,char second) {
    return (kind=='t'?1:kind=='i'?2:kind=='d'?3:0)*26*26+(first-'a')*26+(second-'a');
  }
public:
  bool empty() const { return size_==0; }
  size_t size() const { return size_; }
  bool put(std::string_view rule,double value) {
    // The wire parser validates the full rule before accessing the table.
    const auto key=index(rule[0],rule[1],rule[2]);
    if(present_.test(key))return false;
    present_.set(key);values_[key]=value;++size_;
    return true;
  }
  double boost(char kind,char first,char second) const {
    return values_[index(kind,first,second)];
  }
};
inline thread_local const CorrectionWeights *active_correction_weights = nullptr;
class CorrectionWeightsScope {
  const CorrectionWeights *previous_;
public:
  explicit CorrectionWeightsScope(const CorrectionWeights *weights)
      : previous_(active_correction_weights) { active_correction_weights = weights; }
  ~CorrectionWeightsScope() { active_correction_weights = previous_; }
};
inline bool ValidCorrectionRule(std::string_view rule) {
  return rule.size()==3 && std::string_view("stid").find(rule[0])!=std::string_view::npos && rule[1]>='a' && rule[1]<='z' && rule[2]>='a' && rule[2]<='z' && (rule[0]=='i'||rule[0]=='d'||rule[1]!=rule[2]);
}
inline double CorrectionBoost(char kind, char first, char second) {
  if (!active_correction_weights || active_correction_weights->empty()) return 0;
  return active_correction_weights->boost(kind,first,second);
}
inline CorrectionWeights ParseCorrectionWeights(const std::string &value) {
  if(value.size()>8192)throw std::invalid_argument("Correction weights too large");
  CorrectionWeights result;
  for(size_t start=0;start<value.size();) {
    size_t end=value.find('\n',start);if(end==std::string::npos)end=value.size();
    const auto line=value.substr(start,end-start);
    if(line.size()<5 || line.size()>40 || line[3]!='\t' || !ValidCorrectionRule(std::string_view(line.data(),3)))throw std::invalid_argument("Invalid correction rule");
    const auto number=line.substr(4);char *last=nullptr;
    const double boost=std::strtod(number.c_str(),&last);
    if(last!=number.c_str()+number.size() || !std::isfinite(boost) || boost<0 || boost>2 || result.size()>=128 || !result.put(std::string_view(line.data(),3),boost))
      throw std::invalid_argument("Invalid correction boost");
    start=end+1;
  }
  return result;
}
} // namespace modular_ime
#endif
