#include <algorithm>
// SPDX-License-Identifier: GPL-3.0-or-later
// Application-authored bridge. All librime calls are serialized; no input is logged.
#include <jni.h>
#include <rime_api.h>
#include <rime_levers_api.h>
#include <rime/context.h>
#include <rime/service.h>
#include <rime/schema.h>
#include <rime/config.h>
#include <rime/candidate.h>
#include <filesystem>
#include <map>
#include <cstdint>
#include <mutex>
#include <string>
#include <vector>
#include <stdexcept>
#include <cstring>
#include "rime_bounded_correction.h"
namespace {
std::mutex lock;
RimeApi* api=nullptr;
bool initialized=false;
std::string shared_dir,user_dir;
struct WeightedSession { bool learning; modular_ime::CorrectionWeights weights; bool physical=false; };
std::map<RimeSessionId,WeightedSession> weighted_sessions;
std::string fromJava(JNIEnv* env,jstring value) {
  if(!value) return {};
  // Paths/schema IDs are ASCII or UTF-8. Convert via Java UTF-8 instead of modified UTF-8.
  jclass cls=env->FindClass("java/lang/String");
  auto method=env->GetMethodID(cls,"getBytes","(Ljava/lang/String;)[B");
  jstring charset=env->NewStringUTF("UTF-8");
  auto bytes=(jbyteArray)env->CallObjectMethod(value,method,charset);
  if(env->ExceptionCheck() || !bytes) { env->DeleteLocalRef(charset);env->DeleteLocalRef(cls);return {}; }
  std::string out(env->GetArrayLength(bytes),'\0');
  env->GetByteArrayRegion(bytes,0,(jsize)out.size(),reinterpret_cast<jbyte*>(out.data()));
  env->DeleteLocalRef(bytes);env->DeleteLocalRef(charset);env->DeleteLocalRef(cls);return out;
}
jstring toJava(JNIEnv* env,const std::string& text) {
  auto bytes=env->NewByteArray((jsize)text.size());
  if(!bytes) return nullptr;
  env->SetByteArrayRegion(bytes,0,(jsize)text.size(),reinterpret_cast<const jbyte*>(text.data()));
  jclass cls=env->FindClass("java/lang/String");
  auto ctor=env->GetMethodID(cls,"<init>","([BLjava/lang/String;)V");
  jstring charset=env->NewStringUTF("UTF-8");
  auto out=(jstring)env->NewObject(cls,ctor,bytes,charset);
  env->DeleteLocalRef(bytes);env->DeleteLocalRef(charset);env->DeleteLocalRef(cls);return out;
}
void error(JNIEnv* env,const char* message) {
  if(!env->ExceptionCheck()) { jclass c=env->FindClass("java/lang/IllegalStateException");env->ThrowNew(c,message);env->DeleteLocalRef(c); }
}
std::string safe(const char* s) { return s?s:""; }
constexpr std::uintmax_t kMaxUserDictionaryBytes=512*1024;
RimeLeversApi* user_dictionary_api() {
  if(!initialized || !RIME_API_AVAILABLE(api,find_module))throw std::runtime_error("Rime unavailable");
  auto module=api->find_module("levers");
  if(!RIME_PROVIDED(module,get_api))throw std::runtime_error("Levers unavailable");
  auto levers=reinterpret_cast<RimeLeversApi*>(module->get_api());
  if(!RIME_PROVIDED(levers,export_user_dict) || !RIME_PROVIDED(levers,import_user_dict) ||
     !RIME_PROVIDED(levers,user_dict_iterator_init) || !RIME_PROVIDED(levers,next_user_dict) ||
     !RIME_PROVIDED(levers,user_dict_iterator_destroy))throw std::runtime_error("Levers API unavailable");
  return levers;
}
std::string private_transfer_file(JNIEnv* env,jstring file) {
  auto value=fromJava(env,file);
  if(value.empty() || value.find('\0')!=std::string::npos)throw std::runtime_error("Invalid transfer path");
  namespace fs=std::filesystem;
  const fs::path candidate(value);
  const auto directory=fs::canonical(fs::path(user_dir)).parent_path()/"rime-transfer";
  if(fs::is_symlink(candidate) || !fs::is_regular_file(candidate) ||
     fs::canonical(candidate).parent_path()!=fs::canonical(directory) || candidate.extension()!=".tsv")
    throw std::runtime_error("Transfer must remain private");
  return value;
}
bool user_dictionary_exists(RimeLeversApi* levers) {
  RimeUserDictIterator iterator{};
  if(!levers->user_dict_iterator_init(&iterator))return false;
  bool found=false;
  while(const char* name=levers->next_user_dict(&iterator)) {
    if(std::strcmp(name,"modular_zh")==0){found=true;break;}
  }
  levers->user_dict_iterator_destroy(&iterator);
  return found;
}
int utf16pos(const std::string& s,int bytes) {
  int units=0;for(size_t i=0;i<s.size() && i<(size_t)std::max(0,bytes);) {
    unsigned char c=s[i];size_t n=c<0x80?1:c<0xe0?2:c<0xf0?3:4;
    if(i+n>(size_t)std::max(0,bytes))break;units+=n==4?2:1;i+=n;
  }return units;
}
// Mobile selection commits a confirmed prefix immediately. Keep the real Rime
// segment/candidate and commit notifier (learning/formatters), then compose only
// the untouched suffix, on this same serialized queue.
struct PrefixCarry { size_t position=0; char expected=0, replacement=0; };
PrefixCarry prefix_carry(RimeSessionId id, int index=-1) {
  auto session=rime::Service::instance().GetSession(id);
  auto* context=session?session->context():nullptr;
  if(!context||context->composition().empty())return {};
  const auto& segment=context->composition().back();
  auto candidate=index<0?segment.GetSelectedCandidate():segment.GetCandidateAt(size_t(index));
  if(!candidate)return {};
  const auto comment=candidate->comment();auto marker=comment.find(char(30));
  if(marker==std::string::npos)return {};
  auto value=comment.substr(marker+1);
  if(value.compare(0,2,"2|")==0){
    const auto consumed_end=value.find('|',2);if(consumed_end==std::string::npos)return {};
    value=value.substr(consumed_end+1);
  }
  auto bar=value.find('|');if(bar==std::string::npos)return {};
  value=value.substr(bar+1);
  auto a=value.find(','),b=a==value.npos?a:value.find(',',a+1),c=b==value.npos?b:value.find(',',b+1);
  if(c==value.npos||value.substr(b+1,c-b-1)!="t"||value.size()!=c+3)return {};
  size_t start=0,end=0;
  auto x=std::from_chars(value.data(),value.data()+a,start),y=std::from_chars(value.data()+a+1,value.data()+b,end);
  if(x.ec!=std::errc()||y.ec!=std::errc()||end!=start+2||candidate->end()!=start+1||end>context->input().size())return {};
  const auto& raw=context->input();
  if(raw[start]!=value[c+2]||raw[start+1]!=value[c+1])return {};
  return {start+1,raw[start+1],value[c+2]};
}
int confirmation_index(RimeSessionId id, int key) {
  if (key < '1' || key > '9') return -1;
  RIME_STRUCT(RimeContext, ctx);
  if (!api->get_context(id, &ctx)) return -1;
  const int local = key - '1';
  const int index = local < ctx.menu.num_candidates ? ctx.menu.page_no * ctx.menu.page_size + local : -1;
  api->free_context(&ctx);
  return index;
}
PrefixCarry confirmation_carry(RimeSessionId id, int key) {
  if (key == 0x20) return prefix_carry(id);
  const auto index = confirmation_index(id, key);
  return index >= 0 ? prefix_carry(id, index) : PrefixCarry{};
}
bool retain_repeated_delimiter(RimeSessionId id, int key) {
  if (key != '\'') return false;
  auto session = rime::Service::instance().GetSession(id);
  auto* ctx = session ? session->context() : nullptr;
  if (!ctx || !ctx->caret_pos() || ctx->input()[ctx->caret_pos()-1] != '\'') return false;
  // The upstream speller declines a second delimiter, after which express_editor
  // commits the old candidate. Delimiters belong to unconfirmed spelling here;
  // keep them in the same real Rime composition, including raw Enter/backspace.
  ctx->PushInput(char(key)); ctx->BeginEditing(); return true;
}
void commit_selected_prefix(RimeSessionId id,PrefixCarry carry={}) {
  auto session=rime::Service::instance().GetSession(id);
  auto* context=session?session->context():nullptr;
  if(!context)return;
  auto& composition=context->composition();
  size_t count=0,end=0;
  for(const auto& segment:composition) {
    if(segment.status<rime::Segment::kSelected || segment.start!=end || segment.end<=end)break;
    end=segment.end;++count;
  }
  if(!end || end>=context->input().size())return;
  std::string remaining=context->input().substr(end);
  // A confirmed prefix may end between the two raw letters of a cross-joint
  // swap. Only that verified selected candidate can carry the displaced letter
  // into its suffix; unconfirmed typing and raw Enter stay byte-for-byte intact.
  if(carry.position==end&&!remaining.empty()&&remaining.front()==carry.expected)remaining.front()=carry.replacement;
  while(!remaining.empty() && remaining.front()=='\'')remaining.erase(0,1);
  composition.resize(count);
  composition.Reset(context->input().substr(0,end));
  if(context->Commit() && !remaining.empty())context->set_input(remaining);
}
jobjectArray snapshot(JNIEnv* env,RimeSessionId session,bool handled,const std::string& raw_commit={},int candidate_offset=-1,bool include_source=false,const std::string& source={}) {
  std::vector<std::string> values(8);
  std::vector<std::string> edits;
  std::vector<std::string> addresses;
  auto candidate=[&](const char* text,const char* comment,int address){
    addresses.push_back(std::to_string(address));
    auto visible=safe(comment);const auto marker=visible.find(char(30));
    edits.push_back(marker==visible.npos?"":visible.substr(marker+1));
    if(marker!=visible.npos)visible.resize(marker);
    values.push_back(safe(text));values.push_back(std::move(visible));
  };
  values[0]=safe(api->get_input(session));
  values[4]="0";values[5]="0";values[6]=handled?"1":"0";values[7]="0";
  RIME_STRUCT(RimeCommit, commit);
  if(api->get_commit(session,&commit)) {values[3]=safe(commit.text);api->free_commit(&commit);}
  values[3]+=raw_commit;
  int sel_start=0,sel_end=0,caret=0;
  RIME_STRUCT(RimeContext,ctx);
  if(api->get_context(session,&ctx)) {
    values[1]=safe(ctx.composition.preedit);values[2]=safe(ctx.commit_text_preview);
    sel_start=utf16pos(values[1],ctx.composition.sel_start);sel_end=utf16pos(values[1],ctx.composition.sel_end);caret=utf16pos(values[1],ctx.composition.cursor_pos);
    values[4]=std::to_string(ctx.menu.page_no);values[5]=ctx.menu.is_last_page?"0":"1";
    if(candidate_offset<0){
      int count=ctx.menu.num_candidates; values[7]=std::to_string(count);
      for(int i=0;i<count;i++)candidate(ctx.menu.candidates[i].text,ctx.menu.candidates[i].comment,ctx.menu.page_no*ctx.menu.page_size+i);
    }else{
      RimeCandidateListIterator iterator{};int count=0;bool more=false;
      if(api->candidate_list_from_index(session,&iterator,candidate_offset)){
        while(count<64 && api->candidate_list_next(&iterator)){
          candidate(iterator.candidate.text,iterator.candidate.comment,candidate_offset+count);count++;
        }
        more=count==64 && api->candidate_list_next(&iterator);
        api->candidate_list_end(&iterator);
      }
      values[7]=std::to_string(count);values[4]=std::to_string(candidate_offset/64);values[5]=more?"1":"0";
    }
    api->free_context(&ctx);
  }
  values.push_back(std::to_string(sel_start));values.push_back(std::to_string(sel_end));values.push_back(std::to_string(caret));values.push_back(std::to_string(api->get_caret_pos(session)));
  values.push_back("ce1");values.insert(values.end(),edits.begin(),edits.end());
  values.push_back("ca1");values.insert(values.end(),addresses.begin(),addresses.end());
  if(include_source)values.push_back(source);
  jclass cls=env->FindClass("java/lang/String");
  auto out=env->NewObjectArray((jsize)values.size(),cls,nullptr);
  if(out) for(size_t i=0;i<values.size()&&!env->ExceptionCheck();i++) {
    jstring str=toJava(env,values[i]);env->SetObjectArrayElement(out,(jsize)i,str);if(str)env->DeleteLocalRef(str);
  }
  env->DeleteLocalRef(cls);return out;
}
}
extern "C" JNIEXPORT void JNICALL
Java_me_djyx_modularime_engine_RimeNative_initialize(JNIEnv* env,jobject,jstring shared,jstring user) {
  std::lock_guard<std::mutex> guard(lock);
  if(initialized) return;
  try {
    shared_dir=fromJava(env,shared);user_dir=fromJava(env,user);
    if(shared_dir.empty()||user_dir.empty()) throw std::runtime_error("invalid directories");
    api=rime_get_api();
    RIME_STRUCT(RimeTraits,traits);
    static const char* modules[]={"default","octagram",nullptr};
    traits.modules=modules;
    traits.shared_data_dir=shared_dir.c_str();traits.user_data_dir=user_dir.c_str();
    traits.distribution_name="Jiayu IME alpha";traits.distribution_code_name="modular-ime";
    traits.distribution_version="0.1.0";traits.app_name="rime.modularime";
    traits.min_log_level=3;traits.log_dir="";
    api->setup(&traits);
    if(!api->find_module("octagram")) throw std::runtime_error("missing grammar module");
    api->initialize(&traits);initialized=true;
    if(api->start_maintenance(true)) api->join_maintenance_thread();
  } catch (...) { if(initialized)api->finalize();initialized=false;error(env,"Rime initialization failed. Check packaged schemas and dictionary."); }
}
extern "C" JNIEXPORT jlong JNICALL
Java_me_djyx_modularime_engine_RimeNative_createSession(JNIEnv* env,jobject,jstring schema) {
  std::lock_guard<std::mutex> guard(lock);
  if(!initialized){error(env,"Rime is not initialized");return 0;}
  auto s=api->create_session();auto id=fromJava(env,schema);
  if(!s||!api->select_schema(s,id.c_str())){if(s)api->destroy_session(s);error(env,"Rime schema unavailable; deployment may have failed");return 0;}
  api->set_option(s,"ascii_mode",false);
  weighted_sessions[s]={id=="modular_zh",{}};return (jlong)s;
}
extern "C" JNIEXPORT jobjectArray JNICALL
Java_me_djyx_modularime_engine_RimeNative_command(JNIEnv* env,jobject,jlong handle,jint op,jint value) {
  std::lock_guard<std::mutex> guard(lock);
  auto s=(RimeSessionId)handle;
  if(!initialized||!s||!api->find_session(s)){error(env,"Expired input session");return nullptr;}
  try {
    const auto weights=weighted_sessions.find(s);
    modular_ime::CorrectionWeightsScope learned(weights==weighted_sessions.end()?nullptr:&weights->second.weights);
    modular_ime::CorrectionKeyboardScope keyboard(weights!=weighted_sessions.end()&&weights->second.physical);
    bool handled=true;std::string raw_commit;
    switch(op) {
      case 0: break;
      case 1:
      {
        const auto carry=confirmation_carry(s,value);
        handled=retain_repeated_delimiter(s,value)||api->process_key(s,value,0);
        if(handled&&(value==0x20||(value>='1'&&value<='9')))commit_selected_prefix(s,carry);
        break;
      }
      case 2: {
        RIME_STRUCT(RimeContext,ctx);
        if(api->get_context(s,&ctx)) {
          int index=ctx.menu.page_no*ctx.menu.page_size+value;
          bool valid=value>=0 && value<ctx.menu.num_candidates;
          api->free_context(&ctx);
          const auto carry=valid?prefix_carry(s,index):PrefixCarry{};
          handled=valid && api->select_candidate(s,(size_t)index);
          if(handled)commit_selected_prefix(s,carry);
        } else handled=false;
        break;
      }
      case 3: handled=api->commit_composition(s);break;
      case 4: api->clear_composition(s);break;
      // Direct menu paging also works in schemas without PageUp/PageDown key bindings.
      case 5: handled=api->change_page(s,false);break;
      case 6: handled=api->change_page(s,true);break;
      // Capture and clear on the same ordered native queue: fast Enter cannot lose queued keys.
      case 7: raw_commit=safe(api->get_input(s));api->clear_composition(s);break;
      case 8: api->set_caret_pos(s,std::min((size_t)std::max(0,value),safe(api->get_input(s)).size()));break;
      case 10: break; // Incremental iterator request does not change the native menu page.
      case 11:
      {
        const auto carry=value>=0?prefix_carry(s,value):PrefixCarry{};
        handled=value>=0 && api->select_candidate(s,(size_t)value);
        if(handled)commit_selected_prefix(s,carry);
        break;
      }
      // Physical confirmation must stay ordered even when the schema declines a digit.
      case 12:
      {
        if(value<32||value>126)throw std::runtime_error("Invalid physical confirmation");
        const auto carry=confirmation_carry(s,value);
        // Mobile schemas deliberately omit the desktop selector processor (T9
        // needs digits as spelling). Physical confirmation has its own ordered
        // operation, so valid number choices select the real menu explicitly.
        const auto selected=confirmation_index(s,value);
        handled=selected>=0?api->select_candidate(s,size_t(selected)):api->process_key(s,value,0);
        if(handled)commit_selected_prefix(s,carry);
        if(!handled){raw_commit=safe(api->get_input(s));api->clear_composition(s);raw_commit.push_back((char)value);handled=true;}
        break;
      }
      default: handled=false;
    }
    return snapshot(env,s,handled,raw_commit,op==10?std::max(0,value):-1);
  } catch (...) { error(env,"Rime command failed");return nullptr; }
}
extern "C" JNIEXPORT void JNICALL
Java_me_djyx_modularime_engine_RimeNative_destroySession(JNIEnv*,jobject,jlong handle) {
  std::lock_guard<std::mutex> guard(lock);weighted_sessions.erase((RimeSessionId)handle);if(initialized && handle)api->destroy_session((RimeSessionId)handle);
}
extern "C" JNIEXPORT jobjectArray JNICALL
Java_me_djyx_modularime_engine_RimeNative_appendSpelling(JNIEnv* env,jobject,jlong handle,jstring text) {
  std::lock_guard<std::mutex> guard(lock);
  auto id=(RimeSessionId)handle;
  if(!initialized||!id||!api->find_session(id)){error(env,"Expired input session");return nullptr;}
  try {
    const auto input=fromJava(env,text);
    if(input.size()<2||input.size()>256||!std::all_of(input.begin(),input.end(),[](char c){return c>='a'&&c<='z';}))return nullptr;
    const auto session=rime::Service::instance().GetSession(id);
    auto* ctx=session?session->context():nullptr;
    auto* schema=session?session->schema():nullptr;
    auto* config=schema?schema->config():nullptr;
    if(!ctx||!config||(schema->schema_id()!="modular_zh"&&schema->schema_id()!="modular_zh_private")||ctx->get_option("ascii_mode")||ctx->caret_pos()!=ctx->input().size())return nullptr;
    // The pinned full-pinyin speller accepts every lower-case initial before any
    // other processor. Refuse the fast path if automatic selection/clear or an
    // edited schema would make per-key processing observably different.
    std::string first,alphabet,initials,auto_clear;
    bool auto_select=false;int maximum=0;
    if(!config->GetString("engine/processors/@0",&first)||first!="speller"||!config->GetString("speller/alphabet",&alphabet))return nullptr;
    config->GetString("speller/initials",&initials);config->GetString("speller/auto_clear",&auto_clear);
    config->GetBool("speller/auto_select",&auto_select);config->GetInt("speller/max_code_length",&maximum);
    if(auto_select||maximum>0||(!auto_clear.empty()&&auto_clear!="none"))return nullptr;
    for(char c='a';c<='z';++c)if(alphabet.find(c)==std::string::npos||(!initials.empty()&&initials.find(c)==std::string::npos))return nullptr;
    for(const auto& segment:ctx->composition())if(segment.status>=rime::Segment::kSelected)return nullptr;
    const auto weighted=weighted_sessions.find(id);
    modular_ime::CorrectionWeightsScope learned(weighted==weighted_sessions.end()?nullptr:&weighted->second.weights);
    modular_ime::CorrectionKeyboardScope keyboard(weighted!=weighted_sessions.end()&&weighted->second.physical);
    const auto before=ctx->input();
    // Exactly the accepted speller source edit, with one real composition update.
    // No candidates are fabricated and the full translator/grammar remain active.
    ctx->PushInput(input);ctx->BeginEditing();
    return snapshot(env,id,true,{},-1,true,before);
  }catch(...){error(env,"Rime spelling update failed");return nullptr;}
}
extern "C" JNIEXPORT jint JNICALL
Java_me_djyx_modularime_engine_RimeNative_setCorrectionWeights(JNIEnv* env,jobject,jlong handle,jstring serialized) {
  std::lock_guard<std::mutex> guard(lock);
  try {
    auto found=weighted_sessions.find((RimeSessionId)handle);
    if(!initialized||found==weighted_sessions.end()||!api->find_session((RimeSessionId)handle))throw std::runtime_error("Expired correction session");
    auto parsed=modular_ime::ParseCorrectionWeights(fromJava(env,serialized));
    found->second.weights=found->second.learning?std::move(parsed):modular_ime::CorrectionWeights{};
    return (jint)found->second.weights.size();
  }catch(...){error(env,"Invalid correction learning state");return -1;}
}
extern "C" JNIEXPORT void JNICALL
Java_me_djyx_modularime_engine_RimeNative_setPhysicalKeyboard(JNIEnv* env,jobject,jlong handle,jboolean physical) {
  std::lock_guard<std::mutex> guard(lock);
  auto found=weighted_sessions.find((RimeSessionId)handle);
  if(!initialized||found==weighted_sessions.end()||!api->find_session((RimeSessionId)handle)){error(env,"Expired input session");return;}
  found->second.physical=physical;
}
extern "C" JNIEXPORT jdouble JNICALL
Java_me_djyx_modularime_engine_RimeNative_correctionBoost(JNIEnv* env,jobject,jlong handle,jstring rule) {
  std::lock_guard<std::mutex> guard(lock);
  auto found=weighted_sessions.find((RimeSessionId)handle);const auto key=fromJava(env,rule);
  if(found==weighted_sessions.end()||!modular_ime::ValidCorrectionRule(key))return 0;
  modular_ime::CorrectionWeightsScope learned(&found->second.weights);
  return modular_ime::CorrectionBoost(key[0],key[1],key[2]);
}
extern "C" JNIEXPORT jint JNICALL
Java_me_djyx_modularime_engine_RimeNative_exportUserDictionary(JNIEnv* env,jobject,jstring file) {
  std::lock_guard<std::mutex> guard(lock);
  try {
    // Kotlin has invalidated every handle before entering this call; release sessions even if
    // a later API/path precondition fails, so no unreachable live session retains a database.
    if(initialized)api->cleanup_all_sessions();weighted_sessions.clear();
    auto levers=user_dictionary_api();auto destination=private_transfer_file(env,file);
    // No learned database is an honest empty export, not a fabricated starter dictionary.
    if(!user_dictionary_exists(levers))return 0;
    int count=levers->export_user_dict("modular_zh",destination.c_str());
    if(count<0)throw std::runtime_error("Export failed");
    if(std::filesystem::file_size(destination)>kMaxUserDictionaryBytes) {
      error(env,"User dictionary exceeds 512 KiB export limit");return -1;
    }
    return count;
  } catch (...) {error(env,"Rime user dictionary export failed");return -1;}
}
extern "C" JNIEXPORT jint JNICALL
Java_me_djyx_modularime_engine_RimeNative_importUserDictionary(JNIEnv* env,jobject,jstring file) {
  std::lock_guard<std::mutex> guard(lock);
  try {
    if(initialized)api->cleanup_all_sessions();weighted_sessions.clear();
    auto levers=user_dictionary_api();auto source=private_transfer_file(env,file);
    if(std::filesystem::file_size(source)>kMaxUserDictionaryBytes)throw std::runtime_error("Import limit");
    int count=levers->import_user_dict("modular_zh",source.c_str());
    if(count<0)throw std::runtime_error("Import failed");
    return count;
  } catch (...) {error(env,"Rime user dictionary import failed");return -1;}
}
extern "C" JNIEXPORT void JNICALL
Java_me_djyx_modularime_engine_RimeNative_shutdown(JNIEnv*,jobject) {
  std::lock_guard<std::mutex> guard(lock);weighted_sessions.clear();if(initialized){api->cleanup_all_sessions();api->finalize();initialized=false;}
}
