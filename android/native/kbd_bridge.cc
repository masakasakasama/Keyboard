#include "kbd/kbd_bridge.h"

#include <cstdio>
#include <cstdlib>
#include <utility>
#include <vector>

#include "base/system_util.h"
#include "base/util.h"
#include "data_manager/data_manager.h"
#include "engine/engine.h"
#include "engine/modules.h"
#include "kbd/kana_fix.h"
#include "protocol/candidate_window.pb.h"
#include "protocol/commands.pb.h"
#include "protocol/config.pb.h"
#include "session/session_handler.h"

namespace kbd {
namespace {
using mozc::commands::Command;
using mozc::commands::Input;
using mozc::commands::KeyEvent;
using mozc::commands::Output;
using mozc::commands::Request;
using mozc::commands::SessionCommand;

std::vector<std::string> SplitTab(const std::string& s) {
  std::vector<std::string> out(1);
  for (char c : s) {
    if (c == '\t') out.emplace_back();
    else out.back().push_back(c);
  }
  return out;
}

std::string Q(const std::string& s) {
  std::string r = "\"";
  for (unsigned char c : s) {
    if (c == '"' || c == '\\') { r += '\\'; r += c; }
    else if (c < 0x20) { char b[8]; snprintf(b, sizeof b, "\\u%04x", c); r += b; }
    else r += c;
  }
  return r + "\"";
}

// 半角の ? を含む候補（全角のものが別に出る）。! は Yahoo! のように英字の後なら残す
bool HalfMark(const std::string& s) {
  for (size_t i = 0; i < s.size(); ++i) {
    if (s[i] == '?') return true;
    if (s[i] == '!' && !(i && isalnum(static_cast<unsigned char>(s[i - 1])))) return true;
  }
  return false;
}

std::vector<std::string> Chars(const std::string& s) {
  std::vector<std::string> v;
  for (size_t i = 0; i < s.size();) {
    unsigned char c = s[i];
    size_t n = c < 0x80 ? 1 : c < 0xE0 ? 2 : c < 0xF0 ? 3 : 4;
    v.push_back(s.substr(i, n));
    i += n;
  }
  return v;
}
}  // namespace

struct Bridge::Impl {
  std::unique_ptr<mozc::SessionHandler> handler;
  KanaFix* fix = nullptr;  // 持ち主は handler の中の Modules
  uint64_t id = 0;
  bool context_set = false;  // preceding_text を渡すか
  std::string context;
  int limit = 40;
  Output last;

  Output Run(Input input) {
    Command cmd;
    if (id) input.set_id(id);
    *cmd.mutable_input() = std::move(input);
    handler->EvalCommand(&cmd);
    return cmd.output();
  }
  void FillContext(Input* in) {
    if (context_set) in->mutable_context()->set_preceding_text(context);
  }
  Output Key(const std::string& kana, bool suggest) {
    Input in;
    in.set_type(Input::SEND_KEY);
    in.mutable_key()->set_key_string(kana);
    in.mutable_key()->set_mode(mozc::commands::HIRAGANA);
    in.set_request_suggestion(suggest);
    FillContext(&in);
    return Run(in);
  }
  Output Special(KeyEvent::SpecialKey k, bool shift = false) {
    Input in;
    in.set_type(Input::SEND_KEY);
    in.mutable_key()->set_special_key(k);
    if (shift) in.mutable_key()->add_modifier_keys(KeyEvent::SHIFT);
    FillContext(&in);
    return Run(in);
  }
  Output Cmd(SessionCommand::CommandType t, int cand = -1,
             const std::string& text = "") {
    Input in;
    in.set_type(Input::SEND_COMMAND);
    in.mutable_command()->set_type(t);
    if (cand >= 0) in.mutable_command()->set_id(cand);
    if (!text.empty()) in.mutable_command()->set_text(text);
    FillContext(&in);
    return Run(in);
  }
  void NewSession() {
    if (id) {
      Input del;
      del.set_type(Input::DELETE_SESSION);
      Run(del);
      id = 0;
    }
    Input in;
    in.set_type(Input::CREATE_SESSION);
    in.mutable_capability()->set_text_deletion(mozc::commands::Capability::DELETE_PRECEDING_TEXT);  // 確定の取り消しに要る
    id = Run(in).id();
    // 携帯端末向けの設定。Zinna-IME / Mozc の FillMobileRequest と同じ値。
    Input req;
    req.set_type(Input::SET_REQUEST);
    Request* r = req.mutable_request();
    r->set_zero_query_suggestion(true);
    r->set_mixed_conversion(true);
    r->set_update_input_mode_from_surrounding_text(false);
    r->set_special_romanji_table(Request::TOGGLE_FLICK_TO_HIRAGANA);
    r->set_kana_modifier_insensitive_conversion(true);
    r->set_auto_partial_suggestion(true);
    r->set_candidate_page_size(limit);
    r->set_emoji_rewriter_capability(Request::ALL);  // 打っている途中の候補にも絵文字を出す
    for (auto g : {Request::EMOJI_12_1, Request::EMOJI_13_0, Request::EMOJI_13_1, Request::EMOJI_14_0, Request::EMOJI_15_0, Request::EMOJI_15_1})
      r->add_additional_renderable_character_groups(g);
    Run(req);
    context_set = false;
    context.clear();
    last.Clear();
  }
  void SetConfig(bool incognito = false) {
    Input g;
    g.set_type(Input::GET_CONFIG);
    auto config = Run(g).config();
    config.set_use_kana_modifier_insensitive_conversion(true);
    config.set_use_typing_correction(true);
    config.set_incognito_mode(incognito);
    config.clear_character_form_rules();  // 英字と数字は半角を先に出す
    for (const char* g : {"?!", "(){}[]", ":;", "~"}) {  // 記号は全角
      auto* r = config.add_character_form_rules();
      r->set_group(g);
      r->set_preedit_character_form(mozc::config::Config::FULL_WIDTH);
      r->set_conversion_character_form(mozc::config::Config::FULL_WIDTH);
    }
    for (const char* g : {"A", "0"}) {
      auto* r = config.add_character_form_rules();
      r->set_group(g);
      r->set_preedit_character_form(mozc::config::Config::FULL_WIDTH);
      r->set_conversion_character_form(mozc::config::Config::HALF_WIDTH);
    }
    Input s;
    s.set_type(Input::SET_CONFIG);
    *s.mutable_config() = config;
    Run(s);
  }
  void ClearLearning() {
    Input a;
    a.set_type(Input::CLEAR_USER_HISTORY);
    Run(a);
    Input b;
    b.set_type(Input::CLEAR_USER_PREDICTION);
    Run(b);
  }
  // 未確定の入力があるときだけ取り消す。確定直後に REVERT を送ると、Mozc は
  // 直前の確定の学習と履歴まで取り消すため。
  void CancelIfComposing() {
    if (last.preedit().segment_size()) Cmd(SessionCommand::REVERT);
    last.Clear();
  }

  std::string Json(const Output& o) {
    std::string s = "{\"preedit\":[";
    for (int i = 0; i < o.preedit().segment_size(); ++i) {
      const auto& g = o.preedit().segment(i);
      if (i) s += ",";
      s += "[" + Q(g.key()) + "," + Q(g.value()) + "," +
           (g.annotation() == mozc::commands::Preedit::Segment::HIGHLIGHT ? "1" : "0") + "]";
    }
    s += "],\"cands\":[";
    int n = 0;
    for (const auto& c : o.all_candidate_words().candidates()) {
      if (n >= limit) break;
      if (HalfMark(c.value())) continue;
      if (n++) s += ",";
      s += Q(c.value());
    }
    s += "]";
    // 1番目が打ち間違いの直し案なら、その読み
    if (o.all_candidate_words().candidates_size()) {
      const auto& c = o.all_candidate_words().candidates(0);
      bool fixed = false;
      for (const int a : c.attributes()) fixed |= a == mozc::commands::TYPING_CORRECTION;
      if (fixed) {  // 続きまで予測したものは除く
        std::string typed; float id = 0;
        for (const auto& g : o.preedit().segment()) typed += g.key();
        fixed = false;
        for (const auto& h : fix->Best(typed, &id)) fixed |= h.s == c.key();
      }
      if (fixed) s += ",\"fixed\":" + Q(c.key());
    }
    if (o.has_result()) s += ",\"result\":" + Q(o.result().value());
    return s + "}";
  }
};

Bridge::Bridge(const std::string& data_file, const std::string& profile_dir)
    : impl_(std::make_unique<Impl>()) {
  mozc::SystemUtil::SetUserProfileDirectory(profile_dir);
  auto dm = mozc::DataManager::CreateFromFile(data_file);
  if (!dm.ok()) {
    fprintf(stderr, "cannot load %s\n", data_file.c_str());
    abort();
  }
  auto fix = std::make_unique<KanaFix>();
  impl_->fix = fix.get();
  auto modules = mozc::engine::ModulesPresetBuilder().PresetSupplementalModel(std::move(fix)).Build(*std::move(dm));
  if (!modules.ok()) abort();
  auto engine = mozc::Engine::CreateEngine(*std::move(modules));
  if (!engine.ok()) abort();
  impl_->handler =
      std::make_unique<mozc::SessionHandler>(*std::move(engine));
  impl_->SetConfig();
  impl_->NewSession();
}
Bridge::~Bridge() = default;

std::string Bridge::Eval(const std::string& line) {
  Impl& m = *impl_;
  const auto f = SplitTab(line);
  const std::string arg = f.size() > 1 ? f[1] : "";
  if (f[0] == "clear") {  // 学習を全消去し、新しい入力欄にする
    m.ClearLearning();
    m.NewSession();
    return "{}";
  }
  if (f[0] == "new") {  // 新しい入力欄（学習は残す）
    m.NewSession();
    return "{}";
  }
  if (f[0] == "context") {  // カーソルの前の文章
    m.context_set = true;
    m.context = arg;
    return "{}";
  }
  if (f[0] == "fixdata") {  // かなの打ち間違いを直すための表を読む
    return m.fix->LoadTable(arg) ? "{}" : "{\"error\":\"load\"}";
  }
  if (f[0] == "fix") {  // 打ち間違いの直し案を出すか
    m.fix->on = arg == "1";
    m.fix->roman = false;
    return "{}";
  }
  if (f[0] == "roman") {  // ローマ字入力の直し案: かな,重さ をタブ区切りで
    std::vector<std::pair<std::string, float>> v;
    for (size_t i = 1; i + 1 < f.size(); i += 2) v.emplace_back(f[i], atof(f[i + 1].c_str()));
    m.fix->SetRoman(std::move(v));
    m.fix->on = m.fix->roman = true;
    return "{}";
  }
  if (f[0] == "fixp") {  // 調整用
    auto& p = m.fix->p;
    if (f.size() > 6) { p.scale = atof(f[1].c_str()); p.gate = atof(f[2].c_str()); p.side = atof(f[3].c_str()); p.flick = atof(f[4].c_str()); p.miss = p.swap = atof(f[5].c_str()); p.drop = p.miss + 1; p.mod = atof(f[6].c_str()); m.fix->Tune(); }
    return "{}";
  }
  if (f[0] == "fixtest") {  // 直し案だけを見る
    float id = 0; std::string s = "[";
    for (const auto& h : m.fix->Fix(arg, &id)) { char b[64]; snprintf(b, sizeof b, ",%.1f,%.1f,%.1f],", h.lm, h.ch, id); s += "[" + Q(h.s) + b; }
    if (s.size() > 1) s.pop_back();
    return s + "]";
  }
  if (f[0] == "nocontext") {
    m.context_set = false;
    return "{}";
  }
  if (f[0] == "limit") {
    m.limit = atoi(arg.c_str());
    return "{}";
  }
  if (f[0] == "type") {  // かなを1字ずつ打つ
    m.CancelIfComposing();
    const auto cs = Chars(arg);
    for (size_t i = 0; i < cs.size(); ++i)
      m.last = m.Key(cs[i], i + 1 == cs.size());
    return m.Json(m.last);
  }
  if (f[0] == "steps") {  // 1字打つごとの候補を全部返す
    m.CancelIfComposing();
    std::string s = "[";
    for (const auto& c : Chars(arg)) {
      m.last = m.Key(c, true);
      if (s.size() > 1) s += ",";
      s += m.Json(m.last);
    }
    return s + "]";
  }
  if (f[0] == "space") {  // 変換キー
    m.last = m.Special(KeyEvent::SPACE);
    return m.Json(m.last);
  }
  if (f[0] == "key") {  // 変換中の文節の移動と伸び縮み
    const bool shift = arg == "shrink" || arg == "expand";
    const bool left = arg == "left" || arg == "shrink";
    m.last = m.Special(left ? KeyEvent::LEFT : KeyEvent::RIGHT, shift);
    return m.Json(m.last);
  }
  if (f[0] == "private") {  // 1 の間は学習しない
    m.SetConfig(arg == "1");
    m.NewSession();
    return "{}";
  }
  if (f[0] == "sync") {  // 学習した内容を端末に書き出す
    Input in;
    in.set_type(Input::SYNC_DATA);
    m.Run(in);
    return "{}";
  }
  if (f[0] == "pick") {  // 候補欄から表記を選んで確定する（学習される）
    for (const auto& c : m.last.all_candidate_words().candidates()) {
      if (c.value() == arg) {
        m.last = m.Cmd(SessionCommand::SUBMIT_CANDIDATE, c.id());
        return m.Json(m.last);
      }
    }
    return "{\"error\":\"notfound\"}";
  }
  if (f[0] == "submit") {
    m.last = m.Cmd(SessionCommand::SUBMIT);
    return m.Json(m.last);
  }
  if (f[0] == "undo") {  // 直前の確定の学習を取り消す。画面の文字は呼び出し側で戻す
    m.last = m.Cmd(SessionCommand::UNDO);
    return m.Json(m.last);
  }
  if (f[0] == "cancel") {
    m.CancelIfComposing();
    return "{}";
  }
  if (f[0] == "reverse") {  // Mozc の再変換機能で、確定済みの文を読みに戻す
    m.last = m.Cmd(SessionCommand::CONVERT_REVERSE, -1, arg);
    return m.Json(m.last);
  }
  return "{\"error\":\"unknown\"}";
}

}  // namespace kbd
