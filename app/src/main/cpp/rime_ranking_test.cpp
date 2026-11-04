// SPDX-License-Identifier: GPL-3.0-or-later
// Explicit executable only. Every printed spelling/text is a fixed synthetic fixture.
#include <rime_api.h>
#include <rime/candidate.h>
#include <rime/context.h>
#include <rime/schema.h>
#include <rime/service.h>
#include <rime/gear/grammar.h>
#include <rime/gear/translator_commons.h>
#include <filesystem>
#include <iomanip>
#include <iostream>
#include <memory>

int main(int argc, char** argv) {
  if (argc != 3) { std::cerr << "Usage: rime_ranking_test VERIFIED_SHARED_DIR ISOLATED_USER_DIR\n"; return 2; }
  std::filesystem::create_directories(argv[2]);
  auto api = rime_get_api();
  RIME_STRUCT(RimeTraits, traits);
  static const char* modules[] = {"default", "octagram", nullptr};
  traits.modules = modules; traits.shared_data_dir = argv[1]; traits.user_data_dir = argv[2];
  traits.app_name = "rime.rankingtest"; traits.min_log_level = 3; traits.log_dir = "";
  api->setup(&traits); api->initialize(&traits);
  if (api->start_maintenance(true)) api->join_maintenance_thread();
  auto id = api->create_session();
  if (!api->select_schema(id, "modular_zh")) return 2;
  auto session = rime::Service::instance().GetSession(id);
  auto component = rime::Grammar::Require("grammar");
  std::unique_ptr<rime::Grammar> grammar(component ? component->Create(session->schema()->config()) : nullptr);
  std::cout << std::setprecision(12);
  auto type = [&](const std::string& raw) {
    api->clear_composition(id);
    for (char key : raw) api->process_key(id, key, 0);
  };
  auto inspect = [&](const char* stage, const std::string& raw) {
    type(raw);
    std::cout << "FIXTURE " << stage << " " << raw << '\n';
    auto& composition = session->context()->composition();
    if (composition.empty()) return;
    for (size_t i = 0; i < 8; ++i) {
      auto candidate = composition.back().GetCandidateAt(i); if (!candidate) break;
      auto genuine = rime::Candidate::GetGenuineCandidate(candidate);
      auto phrase = rime::As<rime::Phrase>(genuine);
      std::cout << "candidate=" << i << " text=" << std::quoted(candidate->text())
                << " type=" << candidate->type() << " end=" << candidate->end();
      if (phrase) std::cout << " weight=" << phrase->weight();
      std::cout << '\n';
      auto sentence = rime::As<rime::Sentence>(genuine);
      if (!sentence) continue;
      std::vector<std::string> previous; double total = 0;
      for (size_t p = 0; p < sentence->components().size(); ++p) {
        const auto& entry = sentence->components()[p];
        std::string context;
        for (size_t j = previous.size() > 2 ? previous.size() - 2 : 0; j < previous.size(); ++j) context += previous[j];
        const bool rear = p + 1 == sentence->components().size();
        const auto model = grammar ? grammar->Query(context, entry.text, rear) : -13.815510557964274;
        total += entry.weight + model;
        std::cout << " component=" << std::quoted(entry.text) << " context=" << std::quoted(context)
                  << " word=" << entry.weight << " model=" << model << " total=" << total << '\n';
        previous.push_back(entry.text);
      }
    }
  };
  for (const auto& raw : {"xieyiduan", "xiaoxizhuang", "zhongcuo", "gongzou", "pengyo", "zenkele", "xiyuan", "shengqk", "ziajian"})
    inspect("literal-repair-comparison", raw);
  inspect("fresh", "xieyiduanh");
  for (int repeat = 0; repeat < 2; ++repeat) {
    type("xieyiduan");
    if (!api->select_candidate(id, 0)) return 2;
    RIME_STRUCT(RimeCommit, commit);
    if (!api->get_commit(id, &commit)) return 2;
    const bool verified = commit.text && std::string(commit.text) == "写一段";
    std::cout << "CONFIRMED " << (verified ? "写一段" : "unexpected fixed-fixture result") << '\n';
    api->free_commit(&commit); if (!verified) return 2;
  }
  inspect("confirmed-prefix", "xieyiduanh");
  inspect("confirmed-prefix-full", "xieyiduanhua");
  inspect("confirmed-prefix-explicit", "xie'yi'duan'h");
  if (grammar) for (const auto& target : {"和", "话", "好", "后", "会"})
    std::cout << "MODEL context=写一段 word=" << target << " value=" << grammar->Query("写一段", target, true) << '\n';
  api->destroy_session(id); api->finalize();
  return 0;
}
