// Aseprite
// Copyright (C) 2026  Igara Studio S.A.
//
// This program is distributed under the terms of
// the End-User License Agreement for Aseprite.

#ifndef APP_UI_TOUCH_BAR_LAYOUT_H_INCLUDED
#define APP_UI_TOUCH_BAR_LAYOUT_H_INCLUDED
#pragma once

#include "gfx/point.h"
#include "gfx/rect.h"
#include "gfx/size.h"

#include <algorithm>

namespace app {

// Geometry shared by painting, hit testing, and scrolling. Keep two
// columns so a short screen or the keyboard cannot widen the dock and
// consume the editor's available width.
class TouchBarLayout {
public:
  TouchBarLayout(int itemCount, int itemHeight, int gap)
    : m_itemCount(itemCount)
    , m_itemHeight(itemHeight)
    , m_gap(gap)
  {
  }

  gfx::Size sizeHint(int itemWidth) const
  {
    const int rows = (m_itemCount + kColumns - 1) / kColumns;
    return gfx::Size(kColumns * itemWidth + (kColumns + 1) * m_gap,
                     m_gap + rows * (m_itemHeight + m_gap));
  }

  int maxScrollY(int viewportHeight) const
  {
    return std::max(0, sizeHint(0).h - std::max(0, viewportHeight));
  }

  int clampScrollY(int scrollY, int viewportHeight) const
  {
    return std::clamp(scrollY, 0, maxScrollY(viewportHeight));
  }

  gfx::Rect itemBounds(int i, const gfx::Rect& bounds, int scrollY) const
  {
    const int width = std::max(1, (bounds.w - (kColumns + 1) * m_gap) / kColumns);
    return gfx::Rect(bounds.x + m_gap + (i % kColumns) * (width + m_gap),
                     bounds.y + m_gap + (i / kColumns) * (m_itemHeight + m_gap) -
                       clampScrollY(scrollY, bounds.h),
                     width,
                     m_itemHeight);
  }

  int hitTest(const gfx::Point& point, const gfx::Rect& bounds, int scrollY) const
  {
    // Captured drags can leave the viewport. Offscreen rows must not
    // become clickable outside the bar's clipped painting area.
    if (!bounds.contains(point))
      return -1;
    for (int i = 0; i < m_itemCount; ++i) {
      if (itemBounds(i, bounds, scrollY).contains(point))
        return i;
    }
    return -1;
  }

private:
  static constexpr int kColumns = 2;
  int m_itemCount;
  int m_itemHeight;
  int m_gap;
};

} // namespace app

#endif
