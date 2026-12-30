// 英語の補完・打ち間違い修正・次の単語の予測。
// 候補の点数 = 単語の出やすさ + 直前の単語とのつながり + タッチ位置と各キーの距離
// （すべて -ln(確率) の足し算。小さいほど良い）
#ifndef EN_ENGINE_H_
#define EN_ENGINE_H_
#include <array>
#include <cstdint>
#include <map>
#include <string>
#include <string_view>
#include <vector>

namespace en {

struct Touch { float x, y; char c; };  // 位置（キー幅=1）と、実際に反応したキー

struct Cand {
  std::string word;
  float score;      // 合計
  float freq, link, dist;  // 内訳: 出やすさ / つながりによる増減 / 距離
  bool complete;    // 打った長さで完結する語（補完ではない）
};

struct Result {
  std::string literal;           // 打ったまま。必ず候補に残す
  bool literal_known = false;
  std::vector<Cand> cands;       // 候補（良い順）
  bool split = false;            // 空白の打ち間違いとして、2語に分けた
  std::string autocorrect;       // 空白を打ったとき置き換える語。空なら直さない
};

struct Params {
  float sigma = 0.35f;    // 指のばらつき（キー幅に対する割合）
  float sub_cap = 8.0f;   // 離れたキーとの打ち間違い（つづり間違い）
  float alike = 5.0f;     // 取り違えやすい字（母音どうし、c と s など）
  float skip_vowel = 5.0f;  // 母音の1字抜け
  float twin = 3.0f;      // 重なる字の抜け・余分
  float quote = 1.5f;     // ' の抜け
  float oov_long = 1.5f;  // 辞書にない語の、6字目からの1字あたりの追加。長いほど打ち間違いとみなす
  float skip = 6.0f;      // 1字抜け
  float extra = 6.0f;     // 1字余分
  float more = 0.3f;      // 続けて打った3語目からの、空白の打ち忘れの割合
  float slip = 1.2f;      // 空白の代わりに下の段の字を押したことの追加
  float far = 2.0f;       // 離れたキーが余分に入ったときの追加
  float swap = 5.5f;      // 隣り合う2字の入れ替え
  float first = 2.0f;     // 1文字目を直すときの追加
  float ahead = 0.25f;    // 補完で先に足す1字あたり
  float lm = 1.0f;        // 言葉の点数の重み
  float oov = 15.0f;      // 辞書にない語とみなす点数
  float oov_len = 0.4f;   // その1字あたり
  float margin_known = 5.0f;    // 辞書にある語を直すのに必要な差
  float margin_unknown = 2.2f;  // 辞書にない語を直すのに必要な差
  float margin_cap = 6.0f;      // 文中の大文字始まり（名前など）への追加
  float brief = 0.7f;      // 3字以下の語を直すときの、足りない1字あたりの追加
  float other = 4.0f;      // 打った字で始まる語があるとき、そうでない語を後ろへ下げる
  float cut = 0.5f;        // 辞書にない語を2語以上に分けるのに必要な差
  float margin_noun = 2.0f;   // ドイツ語の文中の大文字始まりへの追加
  float dots = 1.5f;       // ドイツ語で ä ö ü ß の代わりに a o u ss・ae などと打った
  float gap = 5.5f;        // 空白の打ち忘れ・余分な空白
  float apos = 1.5f;       // ' を補うのに必要な、出やすさの差
};

class Engine {
 public:
  Engine() = default;
  Engine(const Engine&) = delete;
  ~Engine();
  bool Load(const std::string& path);   // ファイルを写さず、直接参照する
  bool LoadBytes(std::string bytes);
  bool german() const { return de_; }
  Result Suggest(const std::string& before, const std::vector<Touch>& t, int n) const;
  std::vector<Cand> Next(const std::string& before, int n) const;
  static std::vector<Touch> Centers(const std::string& s);
  static char KeyAt(float x, float y);  // 隙間がなく、必ずどれかのキーになる
  bool Known(const std::string& w) const { return Find(w) >= 0; }
  // 空白の押し間違い（a out → about、th e → the）。直すべきでなければ空
  std::string Join(const std::string& before, const std::string& a, const std::string& b) const;
  std::string Eval(const std::string& line);  // JSON を返すコマンド口
  Params p;

 private:
  // 読み込んだデータの中を指す並び。写しは持たない
  template <class T> struct Arr {
    const T* p = nullptr; size_t n = 0;
    const T* begin() const { return p; } const T* end() const { return p + n; } const T* data() const { return p; }
    const T& operator[](size_t i) const { return p[i]; } size_t size() const { return n; } bool empty() const { return !n; }
  };
  struct Words {   // 語の一覧。場所だけを持つ
    const char* base = nullptr; std::vector<uint32_t> at;
    std::string_view operator[](size_t i) const { return base + at[i]; }
  };
  bool Attach(const char* s, size_t n);
  std::string own_; void* map_ = nullptr; size_t len_map_ = 0;
  struct Head { uint32_t a, b, pos; uint16_t n, bo; };
  struct Node { uint32_t lo, hi; uint32_t child, nchild; char c; bool end; };
  struct Ctx { int h2 = -1, h1 = -1, h3 = -1; };
  struct Head3 { uint32_t a, b, c, pos; uint16_t n, bo; };
  int Find(std::string_view w) const;
  Ctx Context(const std::string& before) const;
  float Lm(const Ctx& c, int w) const;
  float Backoff(const Ctx& c) const;
  const Head* FindHead(const Arr<Head>& h, uint32_t a, uint32_t b) const;
  const Head3* FindQuad(const Ctx& c) const;   // 3語前からのつながり（ENLM3 だけ）
  // 文脈ごとの、次の語の表（1語前・2語前・3語前）
  struct Links { struct Row { const uint32_t* id; const uint16_t* cost; int n; float bo; } v[3]; int n = 0; int at[3] = {0, 0, 0}; };
  Links Find(const Ctx& c) const;
  float Lm(const Links& l, int w) const;
  float LmNext(Links& l, int w) const;
  // 空白の代わりに下の段の字を押した・空白を忘れた（howbare → how are）
  std::string Split(const Ctx& c, const std::vector<Touch>& t, const std::string& low, const std::vector<std::array<float, 31>>& cost, bool names, float* score, int* parts) const;
  float Unknown(const Ctx& c, int len) const { return p.oov + p.oov_len * len + p.oov_long * std::max(0, len - 5) + p.lm * Backoff(c); }
  void Build();

  int Compound(const std::string& w) const;
  std::string_view Show(int w, const Ctx& c) const;   // 前の語に合わせた、大文字・小文字の形
  Words alt_; std::vector<bool> det_;

  bool de_ = false;   // ドイツ語の辞書か
  int n_ = 0;
  Words words_, disp_;
  Arr<uint16_t> uni_;
  Arr<Head> bh_, th_;
  Arr<Head3> qh_;
  Arr<uint32_t> bid_, tid_, qid_;
  Arr<uint16_t> bc_, tc_, qc_;
  std::vector<Node> trie_;
  std::map<std::string, int> short_;  // dont → don't の番号
  std::vector<uint32_t> top_;
  std::vector<float> exp_;             // 点数 → 確率
  std::vector<uint8_t> len_, mark_;    // 字数 / 1: ' を含む 2: ' を省いて打てる形
  // Suggest の作業場所。使い回す（1つのスレッドからだけ呼ぶ）
  mutable std::vector<uint32_t> seen_, full_; mutable std::vector<std::pair<float, int>> near_; mutable std::vector<float> whole_; mutable uint32_t turn_ = 0;
};
}  // namespace en
#endif
