// Aseprite
// Copyright (C) 2026  Igara Studio S.A.
//
// This program is distributed under the terms of
// the End-User License Agreement for Aseprite.

#include "app/ui/touch_bar_layout.h"

#include <gtest/gtest.h>

using namespace app;

namespace {

constexpr int kScale = 2;
constexpr int kItemHeight = 24 * kScale;
constexpr int kItemWidth = 40 * kScale;
constexpr int kGap = 2 * kScale;

} // namespace

TEST(TouchBarLayout, AllButtonsRemainReachableOnShortScreens)
{
  // With or without scripting, the last row (including Keys) must be
  // reachable. Dock::forEachSide uses the hint's width and allocates
  // the remaining viewport height, which can shrink for landscape/IME.
  for (const int count : { 15, 16 }) {
    const TouchBarLayout layout(count, kItemHeight, kGap);
    const auto preferred = layout.sizeHint(kItemWidth);
    EXPECT_EQ(172, preferred.w);
    EXPECT_EQ(420, preferred.h);

    for (const int height : { 840, 420, 360, 240, 160, 104, 56 }) {
      SCOPED_TRACE(::testing::Message() << "items=" << count << " height=" << height);
      const gfx::Rect viewport(17, 23, preferred.w, height);
      for (int i = 0; i < count; ++i) {
        const auto unscrolled = layout.itemBounds(i, viewport, 0);
        const int scroll = layout.clampScrollY(unscrolled.y - viewport.y - kGap, height);
        const auto item = layout.itemBounds(i, viewport, scroll);
        ASSERT_TRUE(viewport.contains(item)) << "Button " << i << " cannot be fully revealed";
        EXPECT_EQ(kItemWidth, item.w);
        EXPECT_EQ(kItemHeight, item.h);
        EXPECT_EQ(i, layout.hitTest(item.center(), viewport, scroll));
        EXPECT_EQ(-1, layout.hitTest(gfx::Point(viewport.x + kGap - 1, item.center().y),
                                    viewport, scroll));
      }
    }
  }
}

TEST(TouchBarLayout, ScrollRangeAdaptsToOrientationAndKeyboard)
{
  const TouchBarLayout layout(16, kItemHeight, kGap);
  int scroll = layout.clampScrollY(9999, 160); // Keyboard visible
  EXPECT_EQ(260, scroll);
  EXPECT_EQ(scroll, layout.maxScrollY(160));

  scroll = layout.clampScrollY(scroll, 360); // Keyboard hidden, landscape
  EXPECT_EQ(60, scroll);
  EXPECT_EQ(scroll, layout.maxScrollY(360));

  scroll = layout.clampScrollY(scroll, 840); // Portrait
  EXPECT_EQ(0, scroll);
  EXPECT_EQ(0, layout.maxScrollY(840));
  EXPECT_EQ(0, layout.clampScrollY(-100, 160));
}

TEST(TouchBarLayout, ClippedRowsAndEmptyCellsCannotBeActivated)
{
  const TouchBarLayout layout(16, kItemHeight, kGap);
  const gfx::Rect viewport(17, 23, layout.sizeHint(kItemWidth).w, 160);
  const int bottom = layout.maxScrollY(viewport.h);
  const auto first = layout.itemBounds(0, viewport, bottom);
  EXPECT_FALSE(viewport.intersects(first));
  EXPECT_EQ(-1, layout.hitTest(first.center(), viewport, bottom));
  const auto last = layout.itemBounds(15, viewport, bottom);
  ASSERT_TRUE(viewport.contains(last));
  EXPECT_EQ(15, layout.hitTest(last.center(), viewport, bottom));
  EXPECT_EQ(-1, layout.hitTest(gfx::Point(last.center().x, viewport.y2()), viewport, bottom));

  const TouchBarLayout withoutScript(15, kItemHeight, kGap);
  EXPECT_EQ(-1, withoutScript.hitTest(last.center(), viewport, bottom));
}

int main(int argc, char** argv)
{
  ::testing::InitGoogleTest(&argc, argv);
  return RUN_ALL_TESTS();
}
