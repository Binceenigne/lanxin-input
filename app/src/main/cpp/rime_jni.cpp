#include <algorithm>
// SPDX-License-Identifier: GPL-3.0-or-later
// Application-authored bridge. All librime calls are serialized; no input is logged.
#include <jni.h>
#include <rime_api.h>
#include <mutex>
#include <string>
#include <vector>
#include <stdexcept>
#include <cstring>
namespace {
std::mutex lock;
RimeApi* api=nullptr;
bool initialized=false;
std::string shared_dir,user_dir;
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
int utf16pos(const std::string& s,int bytes) {
  int units=0;for(size_t i=0;i<s.size() && i<(size_t)std::max(0,bytes);) {
    unsigned char c=s[i];size_t n=c<0x80?1:c<0xe0?2:c<0xf0?3:4;
    if(i+n>(size_t)std::max(0,bytes))break;units+=n==4?2:1;i+=n;
  }return units;
}
jobjectArray snapshot(JNIEnv* env,RimeSessionId session,bool handled,const std::string& raw_commit={},int candidate_offset=-1) {
  std::vector<std::string> values(8);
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
      for(int i=0;i<count;i++){ values.push_back(safe(ctx.menu.candidates[i].text));values.push_back(safe(ctx.menu.candidates[i].comment)); }
    }else{
      RimeCandidateListIterator iterator{};int count=0;bool more=false;
      if(api->candidate_list_from_index(session,&iterator,candidate_offset)){
        while(count<64 && api->candidate_list_next(&iterator)){
          values.push_back(safe(iterator.candidate.text));values.push_back(safe(iterator.candidate.comment));count++;
        }
        more=count==64 && api->candidate_list_next(&iterator);
        api->candidate_list_end(&iterator);
      }
      values[7]=std::to_string(count);values[4]=std::to_string(candidate_offset/64);values[5]=more?"1":"0";
    }
    api->free_context(&ctx);
  }
  values.push_back(std::to_string(sel_start));values.push_back(std::to_string(sel_end));values.push_back(std::to_string(caret));values.push_back(std::to_string(api->get_caret_pos(session)));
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
    traits.shared_data_dir=shared_dir.c_str();traits.user_data_dir=user_dir.c_str();
    traits.distribution_name="Jiayu IME alpha";traits.distribution_code_name="modular-ime";
    traits.distribution_version="0.1.0";traits.app_name="rime.modularime";
    traits.min_log_level=3;traits.log_dir="";
    api->setup(&traits);api->initialize(&traits);initialized=true;
    if(api->start_maintenance(true)) api->join_maintenance_thread();
  } catch (...) { if(initialized)api->finalize();initialized=false;error(env,"Rime initialization failed. Check packaged schemas and dictionary."); }
}
extern "C" JNIEXPORT jlong JNICALL
Java_me_djyx_modularime_engine_RimeNative_createSession(JNIEnv* env,jobject,jstring schema) {
  std::lock_guard<std::mutex> guard(lock);
  if(!initialized){error(env,"Rime is not initialized");return 0;}
  auto s=api->create_session();auto id=fromJava(env,schema);
  if(!s||!api->select_schema(s,id.c_str())){if(s)api->destroy_session(s);error(env,"Rime schema unavailable; deployment may have failed");return 0;}
  api->set_option(s,"ascii_mode",false);return (jlong)s;
}
extern "C" JNIEXPORT jobjectArray JNICALL
Java_me_djyx_modularime_engine_RimeNative_command(JNIEnv* env,jobject,jlong handle,jint op,jint value) {
  std::lock_guard<std::mutex> guard(lock);
  auto s=(RimeSessionId)handle;
  if(!initialized||!s||!api->find_session(s)){error(env,"Expired input session");return nullptr;}
  try {
    bool handled=true;std::string raw_commit;
    switch(op) {
      case 0: break;
      case 1: handled=api->process_key(s,value,0);break;
      case 2: {
        RIME_STRUCT(RimeContext,ctx);
        if(api->get_context(s,&ctx)) {
          int index=ctx.menu.page_no*ctx.menu.page_size+value;
          bool valid=value>=0 && value<ctx.menu.num_candidates;
          api->free_context(&ctx);
          handled=valid && api->select_candidate(s,(size_t)index);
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
      case 11: handled=value>=0 && api->select_candidate(s,(size_t)value);break;
      default: handled=false;
    }
    return snapshot(env,s,handled,raw_commit,op==10?std::max(0,value):-1);
  } catch (...) { error(env,"Rime command failed");return nullptr; }
}
extern "C" JNIEXPORT void JNICALL
Java_me_djyx_modularime_engine_RimeNative_destroySession(JNIEnv*,jobject,jlong handle) {
  std::lock_guard<std::mutex> guard(lock);if(initialized && handle)api->destroy_session((RimeSessionId)handle);
}
extern "C" JNIEXPORT void JNICALL
Java_me_djyx_modularime_engine_RimeNative_shutdown(JNIEnv*,jobject) {
  std::lock_guard<std::mutex> guard(lock);if(initialized){api->cleanup_all_sessions();api->finalize();initialized=false;}
}
