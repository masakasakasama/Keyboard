// 言語データ（ENLM3・かなの並びの表）を小さくしまうための圧縮。元と1バイトも違わない形に戻る。
// 圧縮と展開は同じ手順（Coder の kEnc だけが違う）を通るので、食い違わない。計算は整数だけで行い、機種による差を出さない。
#ifndef KBD_PACK_H_
#define KBD_PACK_H_
#include <string>
#include <string_view>

namespace pack {
// 失敗したら空
std::string Pack(std::string_view raw);
std::string Unpack(std::string_view packed, bool aligned = false);
// ファイルからファイルへ。直接参照できる形（英独は ENLM4、かなの表は KROW）で書く
bool UnpackFile(const std::string& from, const std::string& to);
}  // namespace pack
#endif
