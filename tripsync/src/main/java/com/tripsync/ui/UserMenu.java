package com.tripsync.ui;

import java.util.Optional;

import com.tripsync.data.DataAccessException;
import com.tripsync.data.UserRepository;
import com.tripsync.model.AppUser;
import com.tripsync.nav.Session;

import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;

/**
 * 상단바 오른쪽의 계정 메뉴. 로그인한 이름을 보여 주고 로그아웃할 수 있다.
 *
 * 예전에는 여기서 프로필을 자유롭게 바꿀 수 있었지만, 그러면 비밀번호를 거치지 않고 다른
 * 사람의 모임을 볼 수 있으므로 로그인 기능과 함께 없앴다. 다른 계정으로 시연하려면
 * 로그아웃한 뒤 그 계정으로 로그인한다.
 */
public class UserMenu extends MenuButton {

    public UserMenu() {
        getStyleClass().add("user-chip");
        refresh();
    }

    public final void refresh() {
        Optional<AppUser> current;
        try {
            current = UserRepository.currentUser();
        } catch (DataAccessException e) {
            setText("계정 오류");
            return;
        }

        getItems().clear();
        setText("  " + current.map(AppUser::displayName).orElse("로그인 필요") + "  ");

        current.ifPresent(user -> {
            MenuItem account = new MenuItem("@" + user.loginId() + " 으로 로그인됨");
            account.setDisable(true);
            getItems().addAll(account, new SeparatorMenuItem());
        });

        MenuItem logout = new MenuItem("로그아웃");
        logout.setId("logoutItem");
        logout.setOnAction(e -> Session.logout());
        getItems().add(logout);
    }
}
