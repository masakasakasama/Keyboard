// 標準入力からコマンドを読み、結果を JSON で返す。
//   mozc_kbd --data=mozc.data --profile=DIR
#include <iostream>
#include <string>

#include "absl/flags/flag.h"
#include "base/init_mozc.h"
#include "kbd/kbd_bridge.h"

ABSL_FLAG(std::string, data, "", "mozc.data");
ABSL_FLAG(std::string, profile, "", "学習の保存先");

int main(int argc, char** argv) {
  mozc::InitMozc(argv[0], &argc, &argv);
  kbd::Bridge b(absl::GetFlag(FLAGS_data), absl::GetFlag(FLAGS_profile));
  std::string line;
  while (std::getline(std::cin, line)) std::cout << b.Eval(line) << std::endl;
}
