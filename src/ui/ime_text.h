// Aseprite UI Library
// Copyright (C) 2026 Igara Studio S.A.
//
// This file is released under the terms of the MIT license.
// Read LICENSE.txt for more information.

#ifndef UI_IME_TEXT_H_INCLUDED
#define UI_IME_TEXT_H_INCLUDED
#pragma once

#include "base/utf8_decode.h"

#include <algorithm>
#include <string>
#include <vector>

namespace ui {

struct ImeTextDeletion {
  std::string text;
  size_t selectionBegin;
  size_t selectionEnd;
};

// Convert Android IME lengths against the actual UTF-8 editor contents.
// Selection offsets are UTF-8 byte positions; the selected text is preserved,
// as required by InputConnection.deleteSurroundingText(). A UTF-16 request
// ending inside a surrogate pair removes the whole code point, keeping valid
// Unicode without consuming the neighboring character.
inline ImeTextDeletion delete_ime_surrounding_text(const std::string& text,
                                                  size_t selectionBegin,
                                                  size_t selectionEnd,
                                                  int beforeLength,
                                                  int afterLength,
                                                  bool codePoints)
{
  selectionBegin = std::min(selectionBegin, text.size());
  selectionEnd = std::clamp(selectionEnd, selectionBegin, text.size());
  ImeTextDeletion result{ text, selectionBegin, selectionEnd };
  if (beforeLength < 0 || afterLength < 0)
    return result;

  std::vector<size_t> offsets{ 0 };
  std::vector<int> units;
  base::utf8_decode decoder(text);
  while (!decoder.is_end()) {
    const auto codepoint = decoder.next();
    if (!decoder.is_valid())
      return result;
    units.push_back(codePoints || codepoint <= 0xffff ? 1 : 2);
    offsets.push_back(decoder.pos() - text.begin());
  }
  const auto begin = std::lower_bound(offsets.begin(), offsets.end(), selectionBegin);
  const auto end = std::lower_bound(offsets.begin(), offsets.end(), selectionEnd);
  if (*begin != selectionBegin || *end != selectionEnd)
    return result;

  size_t first = begin - offsets.begin();
  size_t last = end - offsets.begin();
  while (first > 0 && beforeLength > 0)
    beforeLength -= units[--first];
  while (last < units.size() && afterLength > 0)
    afterLength -= units[last++];

  result.text.erase(selectionEnd, offsets[last] - selectionEnd);
  result.text.erase(offsets[first], selectionBegin - offsets[first]);
  result.selectionBegin = offsets[first];
  result.selectionEnd = result.selectionBegin + selectionEnd - selectionBegin;
  return result;
}

} // namespace ui

#endif
