// Aseprite
// Copyright (C) 2026  Igara Studio S.A.
//
// This program is distributed under the terms of
// the End-User License Agreement for Aseprite.

package org.aseprite.android;

import android.content.Context;
import android.text.Editable;
import android.text.InputType;
import android.text.Selection;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;

// Invisible view that receives the text from the on-screen keyboard
// (IME) and sends committed text and special keys to the native queue.
class TextInputView extends View {

    TextInputView(Context context) {
        super(context);
        setFocusable(true);
        setFocusableInTouchMode(true);
    }

    @Override
    public boolean onCheckIsTextEditor() {
        return true;
    }

    @Override
    public InputConnection onCreateInputConnection(EditorInfo outAttrs) {
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN | EditorInfo.IME_FLAG_NO_EXTRACT_UI
            | EditorInfo.IME_ACTION_DONE;
        outAttrs.initialSelStart = 0;
        outAttrs.initialSelEnd = 0;
        return new AsepriteInputConnection(this);
    }

    private static class AsepriteInputConnection extends BaseInputConnection {
        private final Editable mEditable = Editable.Factory.getInstance().newEditable("");
        private boolean mComposing;

        AsepriteInputConnection(View view) {
            super(view, true);
            Selection.setSelection(mEditable, 0);
        }

        @Override
        public Editable getEditable() {
            return mEditable;
        }

        private void clearComposingText() {
            mComposing = false;
            mEditable.clear();
            Selection.setSelection(mEditable, 0);
        }

        @Override
        public boolean commitText(CharSequence text, int newCursorPosition) {
            if (text != null && text.length() > 0)
                AsepriteActivity.sendText(text.toString());
            clearComposingText();
            return true;
        }

        @Override
        public boolean setComposingText(CharSequence text, int newCursorPosition) {
            mComposing = true;
            return super.setComposingText(text, newCursorPosition);
        }

        @Override
        public boolean finishComposingText() {
            if (mComposing && mEditable.length() > 0)
                AsepriteActivity.sendText(mEditable.toString());
            clearComposingText();
            return super.finishComposingText();
        }

        @Override
        public boolean deleteSurroundingText(int beforeLength, int afterLength) {
            if (mComposing)
                return super.deleteSurroundingText(beforeLength, afterLength);
            deleteNativeText(beforeLength, afterLength);
            return true;
        }

        @Override
        public boolean deleteSurroundingTextInCodePoints(int beforeLength, int afterLength) {
            if (mComposing)
                return super.deleteSurroundingTextInCodePoints(beforeLength, afterLength);
            deleteNativeText(beforeLength, afterLength);
            return true;
        }

        private static void sendKey(int keyCode) {
            AsepriteActivity.sendImeKey(keyCode, KeyEvent.ACTION_DOWN, 0);
            AsepriteActivity.sendImeKey(keyCode, KeyEvent.ACTION_UP, 0);
        }

        private static void deleteNativeText(int beforeLength, int afterLength) {
            for (int i = 0; i < beforeLength; ++i)
                sendKey(KeyEvent.KEYCODE_DEL);
            for (int i = 0; i < afterLength; ++i)
                sendKey(KeyEvent.KEYCODE_FORWARD_DEL);
        }

        @Override
        public boolean performEditorAction(int editorAction) {
            finishComposingText();
            sendKey(KeyEvent.KEYCODE_ENTER);
            return true;
        }

        @Override
        public boolean sendKeyEvent(KeyEvent event) {
            if (event.getAction() == KeyEvent.ACTION_MULTIPLE && event.getCharacters() != null)
                AsepriteActivity.sendText(event.getCharacters());
            else
                AsepriteActivity.sendImeKey(event.getKeyCode(), event.getAction(), event.getMetaState());
            return true;
        }
    }
}
