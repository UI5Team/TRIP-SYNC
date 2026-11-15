package com.tripsync.controller;

import java.util.List;

import com.tripsync.data.DataAccessException;
import com.tripsync.data.FriendRepository;
import com.tripsync.data.GroupRepository;
import com.tripsync.data.UserRepository;
import com.tripsync.model.Group;
import com.tripsync.nav.RoutedController;
import com.tripsync.nav.Router;
import com.tripsync.net.Messages.FriendOverview;
import com.tripsync.net.Messages.SearchResult;
import com.tripsync.net.Messages.UserCard;
import com.tripsync.ui.Avatar;
import com.tripsync.ui.Dialogs;
import com.tripsync.ui.EmptyState;
import com.tripsync.ui.Toast;

import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/**
 * 친구 화면: 아이디로 찾기 → 친구 요청 → 상대가 수락 → 친구.
 * 친구에게는 초대 코드 없이 내 모임을 바로 열어 줄 수 있다 (친구가 바로 참여자가 된다).
 * 요청 · 수락은 서버가 상대 앱에도 바로 알린다.
 */
public class FriendsController implements RoutedController {

    @FXML private TextField searchField;
    @FXML private Button searchButton;
    @FXML private Label searchError;
    @FXML private VBox searchResultBox;

    @FXML private VBox incomingSection;
    @FXML private Label incomingCount;
    @FXML private VBox incomingBox;

    @FXML private Label friendCount;
    @FXML private VBox friendBox;

    @FXML private VBox outgoingSection;
    @FXML private Label outgoingCount;
    @FXML private VBox outgoingBox;

    /** '모임에 초대' 메뉴에 보여 줄 내 모임. render() 마다 한 번 읽는다. */
    private List<Group> myGroups = List.of();

    @FXML
    private void initialize() {
        searchButton.setOnAction(e -> search());
        searchField.setOnAction(e -> search());
        searchField.textProperty().addListener((obs, old, now) -> show(searchError, false));
    }

    @Override
    public void onEnter(Object param) {
        render();
        searchField.requestFocus();
    }

    // ---- 목록 ---------------------------------------------------------------------

    private void render() {
        FriendOverview overview;
        try {
            overview = FriendRepository.overview();
            myGroups = GroupRepository.findAllForUser(UserRepository.currentUserId());
        } catch (DataAccessException e) {
            friendBox.getChildren().setAll(EmptyState
                    .of("친구 목록을 불러오지 못했습니다", e.getMessage())
                    .primary("다시 시도", this::render)
                    .build());
            show(incomingSection, false);
            show(outgoingSection, false);
            return;
        }

        incomingBox.getChildren().clear();
        for (UserCard card : overview.incoming()) {
            incomingBox.getChildren().add(row(card, "나에게 친구 요청을 보냈습니다",
                    button("수락", "button-primary", () -> accept(card)),
                    button("거절", "button-ghost", () -> remove(card, "요청을 거절했습니다."))));
        }
        incomingCount.setText(String.valueOf(overview.incoming().size()));
        show(incomingSection, !overview.incoming().isEmpty());

        friendBox.getChildren().clear();
        friendCount.setText(overview.friends().isEmpty() ? "" : overview.friends().size() + "명");
        if (overview.friends().isEmpty()) {
            friendBox.getChildren().add(EmptyState
                    .of("아직 친구가 없습니다",
                            "위에서 친구의 아이디를 찾아 요청을 보내 보세요. 상대가 수락하면 여기에 나타납니다.")
                    .primary("아이디 입력하기", () -> searchField.requestFocus())
                    .build());
        }
        for (UserCard card : overview.friends()) {
            String meta = card.sharedGroups() > 0
                    ? "함께하는 모임 " + card.sharedGroups() + "개"
                    : "아직 함께하는 모임이 없습니다";
            friendBox.getChildren().add(row(card, meta,
                    inviteMenu(card),
                    button("삭제", "button-danger", () -> confirmRemove(card))));
        }

        outgoingBox.getChildren().clear();
        for (UserCard card : overview.outgoing()) {
            outgoingBox.getChildren().add(row(card, "응답을 기다리는 중",
                    button("요청 취소", "button-ghost", () -> remove(card, "보낸 요청을 취소했습니다."))));
        }
        outgoingCount.setText(overview.outgoing().isEmpty() ? "" : overview.outgoing().size() + "명");
        show(outgoingSection, !overview.outgoing().isEmpty());
    }

    // ---- 찾기 ---------------------------------------------------------------------

    private void search() {
        String loginId = UserRepository.normalizeLoginId(searchField.getText());
        searchResultBox.getChildren().clear();
        if (loginId.isEmpty()) {
            showSearchError("찾을 친구의 아이디를 입력해 주세요.");
            return;
        }

        SearchResult result;
        try {
            result = FriendRepository.search(loginId);
        } catch (DataAccessException e) {
            showSearchError(e.getMessage());
            return;
        }
        if (result == null) {
            showSearchError("'" + loginId + "' 아이디를 찾지 못했습니다. 아이디를 정확히 입력했는지 확인해 주세요.");
            return;
        }

        UserCard card = result.user();
        Node action = switch (result.relation()) {
            case NONE -> button("친구 요청", "button-primary", () -> request(card));
            case REQUEST_RECEIVED -> button("요청 수락", "button-primary", () -> accept(card));
            case REQUEST_SENT -> status("요청을 보냈습니다");
            case FRIEND -> status("이미 친구입니다");
            case SELF -> status("내 계정입니다");
        };
        searchResultBox.getChildren().add(row(card, "@" + card.loginId(), action));
    }

    // ---- 동작 ---------------------------------------------------------------------

    private void request(UserCard card) {
        try {
            Toast.success(FriendRepository.request(card.loginId()));
            searchField.clear();
            searchResultBox.getChildren().clear();
            render();
        } catch (DataAccessException e) {
            Toast.warn(e.getMessage());
        }
    }

    private void accept(UserCard card) {
        try {
            FriendRepository.accept(card.userId());
            Toast.success(card.displayName() + " 님과 친구가 되었습니다.");
            searchResultBox.getChildren().clear();
            render();
        } catch (DataAccessException e) {
            Toast.warn(e.getMessage());
            render();
        }
    }

    private void confirmRemove(UserCard card) {
        if (Dialogs.confirm("친구 삭제",
                "'" + card.displayName() + "' 님을 친구에서 삭제합니다.",
                "이미 함께 있는 모임과 일정은 그대로 남습니다. 다시 친구가 되려면 요청을 새로 보내야 합니다.",
                "삭제")) {
            remove(card, card.displayName() + " 님을 친구에서 삭제했습니다.");
        }
    }

    private void remove(UserCard card, String doneMessage) {
        try {
            FriendRepository.remove(card.userId());
            Toast.success(doneMessage);
        } catch (DataAccessException e) {
            Toast.warn(e.getMessage());
        }
        render();
    }

    private Node inviteMenu(UserCard friend) {
        MenuButton menu = new MenuButton("모임에 초대");
        menu.getStyleClass().add("invite-menu");

        if (myGroups.isEmpty()) {
            MenuItem none = new MenuItem("먼저 모임을 만들어 주세요");
            none.setDisable(true);
            menu.getItems().add(none);
            return menu;
        }
        for (Group group : myGroups) {
            MenuItem item = new MenuItem(group.name());
            item.setOnAction(e -> invite(friend, group));
            menu.getItems().add(item);
        }
        return menu;
    }

    private void invite(UserCard friend, Group group) {
        try {
            boolean newly = FriendRepository.inviteToGroup(group.id(), friend.userId());
            Toast.success(newly
                    ? friend.displayName() + " 님을 '" + group.name() + "' 모임에 초대했습니다."
                    : friend.displayName() + " 님은 이미 '" + group.name() + "' 모임에 있습니다.");
            Router.refreshChrome();
            render();
        } catch (DataAccessException e) {
            Toast.warn(e.getMessage());
        }
    }

    // ---- 화면 조각 -------------------------------------------------------------------

    private Node row(UserCard card, String meta, Node... actions) {
        Label name = new Label(card.displayName());
        name.getStyleClass().add("card-title");

        Label sub = new Label("@" + card.loginId() + (meta.startsWith("@") ? "" : "  ·  " + meta));
        sub.getStyleClass().add("card-meta");

        VBox texts = new VBox(2, name, sub);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        HBox row = new HBox(12, Avatar.of(card.displayName(), 38), texts, spacer);
        row.getChildren().addAll(actions);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().addAll("card", "friend-row");
        return row;
    }

    private static Button button(String text, String styleClass, Runnable action) {
        Button button = new Button(text);
        button.getStyleClass().add(styleClass);
        button.setOnAction(e -> action.run());
        return button;
    }

    private static Label status(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("relation-status");
        return label;
    }

    private void showSearchError(String message) {
        searchError.setText(message);
        show(searchError, true);
    }

    private static void show(Node node, boolean visible) {
        node.setVisible(visible);
        node.setManaged(visible);
    }
}
