#ifndef MODULAR_IME_RIME_CORRECTION_WEIGHTS_H_
#define MODULAR_IME_RIME_CORRECTION_WEIGHTS_H_
#include <cmath>
#include <cstdlib>
#include <map>
#include <stdexcept>
#include <string>
#include <string_view>
namespace modular_ime {
using CorrectionWeights = std::map<std::string, double, std::less<>>;
inline thread_local const CorrectionWeights *active_correction_weights = nullptr;
class CorrectionWeightsScope {
  const CorrectionWeights *previous_;
public:
  explicit CorrectionWeightsScope(const CorrectionWeights *weights)
      : previous_(active_correction_weights) { active_correction_weights = weights; }
  ~CorrectionWeightsScope() { active_correction_weights = previous_; }
};
inline bool ValidCorrectionRule(std::string_view rule) {
  return rule.size()==3 && (rule[0]=='s'||rule[0]=='t') && rule[1]>='a' && rule[1]<='z' && rule[2]>='a' && rule[2]<='z' && rule[1]!=rule[2];
}
inline double CorrectionBoost(char kind, char first, char second) {
  if (!active_correction_weights || active_correction_weights->empty()) return 0;
  const char rule[] = {kind, first, second};
  auto found=active_correction_weights->find(std::string_view(rule,3));
  return found==active_correction_weights->end()?0:found->second;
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
    if(last!=number.c_str()+number.size() || !std::isfinite(boost) || boost<0 || boost>2 || result.size()>=128 || !result.emplace(line.substr(0,3),boost).second)
      throw std::invalid_argument("Invalid correction boost");
    start=end+1;
  }
  return result;
}
} // namespace modular_ime
#endif
