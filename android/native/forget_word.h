// 「この言葉の記憶を消す」ための、言葉の見つけ方。
#ifndef MOZC_CONVERTER_FORGET_WORD_H_
#define MOZC_CONVERTER_FORGET_WORD_H_

#include <algorithm>
#include <cstddef>
#include <string>
#include <string_view>
#include <vector>

namespace mozc {

// text の中で「1つの言葉」と見なせる部分を、順に hit に渡す。hit が true を返したら true。
// ・全体と、後ろに助詞がついた形は、どんな言葉でも
// ・途中にある部分は、2字以上で漢字・カタカナ・英字を含むものだけ（「ない」で「少ない」を消さない）。英字は単語の切れ目で
template <typename F>
bool AnyWord(std::string_view text, F hit) {
  constexpr size_t kMax = 24;
  std::string s(text);
  for (char& c : s) if (c >= 'A' && c <= 'Z') c += 'a' - 'A';
  const std::string_view v = s;
  if (v.empty()) return false;
  if (hit(v)) return true;
  for (const std::string_view p : {"は", "が", "を", "に", "で", "と", "も", "の", "へ", "や", "から", "まで", "には", "では", "とは", "って"}) {
    if (v.size() > p.size() && v.substr(v.size() - p.size()) == p && hit(v.substr(0, v.size() - p.size()))) return true;
  }
  std::vector<size_t> at;  // 文字の始まり
  for (size_t i = 0; i < v.size(); ++i) if ((v[i] & 0xC0) != 0x80) at.push_back(i);
  at.push_back(v.size());
  const auto letter = [&](size_t i) { return i < v.size() && ((v[i] >= 'a' && v[i] <= 'z') || (v[i] >= '0' && v[i] <= '9')); };
  const auto hiragana = [&](size_t i) {
    return v.size() - i >= 3 && v[i] == '\xE3' && (v[i + 1] == '\x81' || (v[i + 1] == '\x82' && static_cast<unsigned char>(v[i + 2]) < 0xA0));
  };
  for (size_t i = 0; i + 1 < at.size(); ++i) {
    if (letter(at[i]) && at[i] > 0 && letter(at[i] - 1)) continue;
    bool content = false;
    for (size_t j = i + 1; j < at.size() && j - i <= kMax; ++j) {
      content |= !hiragana(at[j - 1]);
      if (j - i < 2 || !content || (letter(at[j] - 1) && letter(at[j]))) continue;
      if (hit(v.substr(at[i], at[j] - at[i]))) return true;
    }
  }
  return false;
}

}  // namespace mozc
#endif  // MOZC_CONVERTER_FORGET_WORD_H_
