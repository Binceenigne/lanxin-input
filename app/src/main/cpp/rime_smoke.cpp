#include <rime_api.h>
#include <iostream>
#include <filesystem>
#include <string>
int main(int argc,char** argv) {
  if(argc!=3) {std::cerr<<"Usage: rime_smoke SHARED_DIR TEMP_USER_DIR\n";return 2;}
  std::filesystem::create_directories(argv[2]);
  auto api=rime_get_api();RIME_STRUCT(RimeTraits,t);
  static const char* modules[]={"default","octagram",nullptr};t.modules=modules;
  t.shared_data_dir=argv[1];t.user_data_dir=argv[2];t.app_name="rime.modulartest";
  api->setup(&t);api->initialize(&t);
  if(api->start_maintenance(true))api->join_maintenance_thread();
  int failures=0;
  for(auto schema:{"modular_zh","modular_t9","modular_zh_private","modular_t9_private"}) {
    auto s=api->create_session();
    if(!api->select_schema(s,schema)){std::cerr<<"FAIL schema "<<schema<<"\n";failures++;continue;}
    std::string keys=std::string(schema).find("t9")!=std::string::npos?"64426":"nihao";
    for(char c:keys)api->process_key(s,c,0);
    RIME_STRUCT(RimeContext,ctx);
    if(!api->get_context(s,&ctx)||ctx.menu.num_candidates==0){std::cerr<<"FAIL candidates "<<schema<<"\n";failures++;}
    else {bool found=false;for(int i=0;i<ctx.menu.num_candidates;i++)if(std::string(ctx.menu.candidates[i].text)=="你好")found=true;
      std::cout<<schema<<": "<<ctx.menu.num_candidates<<" candidates; nihao="<<found<<"\n";if(!found)failures++;api->free_context(&ctx);}
    api->destroy_session(s);
  }
  api->finalize();return failures?1:0;
}
