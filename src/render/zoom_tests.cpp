// Aseprite Render Library
// Copyright (c) 2026 Igara Studio S.A.
//
// This file is released under the terms of the MIT license.
// Read LICENSE.txt for more information.

#ifdef HAVE_CONFIG_H
  #include "config.h"
#endif

#include "base/platform.h"
#include "render/zoom.h"

#include <gtest/gtest.h>

using namespace render;

TEST(Zoom, LimitsAndLevelRoundTrips)
{
  const int last = Zoom::linearValues() - 1;
  auto zoom = Zoom::fromLinearScale(0);
  EXPECT_EQ(Zoom(1, 64), zoom);
  EXPECT_EQ(zoom, Zoom::fromLinearScale(-1));
  EXPECT_FALSE(zoom.out());

  for (int i = 0; i <= last; ++i) {
    const auto level = Zoom::fromLinearScale(i);
    EXPECT_EQ(level, zoom);
    EXPECT_EQ(i, level.linearScale());
    EXPECT_EQ(level, Zoom::fromScale(level.scale()));
    if (i < last) {
      ASSERT_TRUE(zoom.in());
      EXPECT_GT(zoom.scale(), level.scale());
    }
  }

  EXPECT_EQ(Zoom(64, 1), zoom);
  EXPECT_EQ(zoom, Zoom::fromLinearScale(last + 1));
  EXPECT_FALSE(zoom.in());
  for (int i = last - 1; i >= 0; --i) {
    ASSERT_TRUE(zoom.out());
    EXPECT_EQ(Zoom::fromLinearScale(i), zoom);
  }
  EXPECT_FALSE(zoom.out());
}

#if LAF_ANDROID
TEST(Zoom, FineStepsAcrossFullAndroidRange)
{
  for (int i = 1; i < Zoom::linearValues(); ++i) {
    const double previous = Zoom::fromLinearScale(i - 1).scale();
    const double current = Zoom::fromLinearScale(i).scale();
    EXPECT_LE(current / previous, 1.0625) << "Between " << previous << " and " << current;
  }
}

TEST(Zoom, ExistingAndroidLevelsRemainAvailable)
{
  // Include reciprocal levels that are not powers of two, and fractional
  // levels supported before fine steps were extended to the whole range.
  const Zoom levels[] = {
    Zoom(1, 48), Zoom(1, 24), Zoom(1, 12), Zoom(1, 6), Zoom(1, 5), Zoom(1, 3),
    Zoom(5, 8), Zoom(3, 4), Zoom(7, 8), Zoom(5, 4), Zoom(3, 2), Zoom(7, 4),
    Zoom(9, 4), Zoom(5, 2), Zoom(11, 4), Zoom(13, 4), Zoom(7, 2), Zoom(15, 4),
  };
  for (const auto& level : levels)
    EXPECT_EQ(level, Zoom::fromScale(level.scale()));
}
#endif

int main(int argc, char** argv)
{
  ::testing::InitGoogleTest(&argc, argv);
  return RUN_ALL_TESTS();
}
