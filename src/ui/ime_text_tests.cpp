// Aseprite UI Library
// Copyright (C) 2026 Igara Studio S.A.
//
// This file is released under the terms of the MIT license.
// Read LICENSE.txt for more information.

#include "ui/ime_text.h"

#include <gtest/gtest.h>
#include <limits>

using ui::delete_ime_surrounding_text;

TEST(ImeText, SupplementaryCharactersUseUtf16Lengths)
{
  const std::string text = u8"A😀😀";
  EXPECT_EQ("A", delete_ime_surrounding_text(text, text.size(), text.size(), 4, 0, false).text);
  auto first = delete_ime_surrounding_text(text, text.size(), text.size(), 2, 0, false);
  EXPECT_EQ(u8"A😀", first.text);
  auto second = delete_ime_surrounding_text(first.text, first.selectionBegin,
                                           first.selectionEnd, 2, 0, false);
  EXPECT_EQ("A", second.text);
  EXPECT_EQ(1u, second.selectionBegin);
}

TEST(ImeText, AsciiFollowingEmojiDoesNotLoseEarlierCharacters)
{
  const std::string text = u8"A😀B";
  auto first = delete_ime_surrounding_text(text, text.size(), text.size(), 1, 0, false);
  EXPECT_EQ(u8"A😀", first.text);
  auto second = delete_ime_surrounding_text(first.text, first.selectionBegin,
                                           first.selectionEnd, 2, 0, false);
  EXPECT_EQ("A", second.text);
}

TEST(ImeText, ActualCursorPositionControlsBothDeletionDirections)
{
  const std::string text = u8"A😀B😀C";
  const size_t caret = std::string(u8"A😀B").size();
  auto forward = delete_ime_surrounding_text(text, caret, caret, 0, 2, false);
  EXPECT_EQ(u8"A😀BC", forward.text);
  EXPECT_EQ(caret, forward.selectionBegin);
  auto middle = delete_ime_surrounding_text(text, caret, caret, 3, 2, false);
  EXPECT_EQ("AC", middle.text);
  EXPECT_EQ(1u, middle.selectionBegin);
}

TEST(ImeText, CodePointDeletionHasDifferentLengths)
{
  const std::string text = u8"A😀😀";
  EXPECT_EQ(u8"A😀", delete_ime_surrounding_text(text, text.size(), text.size(), 1, 0, true).text);
  EXPECT_EQ("A", delete_ime_surrounding_text(text, text.size(), text.size(), 2, 0, true).text);
  EXPECT_EQ(u8"A😀", delete_ime_surrounding_text(text, 1, 1, 0, 1, true).text);
}

TEST(ImeText, SelectionIsPreservedWhileSurroundingTextIsDeleted)
{
  const std::string text = u8"A😀selected😀Z";
  const size_t begin = std::string(u8"A😀").size();
  const size_t end = begin + 8;
  auto result = delete_ime_surrounding_text(text, begin, end, 2, 2, false);
  EXPECT_EQ("AselectedZ", result.text);
  EXPECT_EQ(1u, result.selectionBegin);
  EXPECT_EQ(9u, result.selectionEnd);
}

TEST(ImeText, SupplementaryBoundariesRemainValidUnicode)
{
  const std::string text = u8"A😀Z";
  const size_t caret = std::string(u8"A😀").size();
  EXPECT_EQ("AZ", delete_ime_surrounding_text(text, caret, caret, 1, 0, false).text);
  EXPECT_EQ("AZ", delete_ime_surrounding_text(text, 1, 1, 0, 1, false).text);
}

TEST(ImeText, NewlinesAndCombiningSequencesUseActualCodePoints)
{
  const std::string text = u8"A\n😀e\u0301Z";
  const size_t caret = std::string(u8"A\n😀e\u0301").size();
  EXPECT_EQ("AZ", delete_ime_surrounding_text(text, caret, caret, 5, 0, false).text);
  const size_t emojiEnd = std::string(u8"A\n😀").size();
  EXPECT_EQ(u8"Ae\u0301Z", delete_ime_surrounding_text(text, emojiEnd, emojiEnd, 3, 0, false).text);
}

TEST(ImeText, EmptyZeroNegativeAndOversizedLengths)
{
  const auto maximum = std::numeric_limits<int>::max();
  EXPECT_EQ("", delete_ime_surrounding_text("", 0, 0, maximum, maximum, false).text);
  EXPECT_EQ("abc", delete_ime_surrounding_text("abc", 1, 1, 0, 0, false).text);
  EXPECT_EQ("abc", delete_ime_surrounding_text("abc", 1, 1, -1, 2, false).text);
  EXPECT_EQ("", delete_ime_surrounding_text("abc", 1, 1, maximum, maximum, false).text);
}

int main(int argc, char** argv)
{
  ::testing::InitGoogleTest(&argc, argv);
  return RUN_ALL_TESTS();
}
